package com.kkabi.comicviewer.core.parser

import android.annotation.SuppressLint
import android.content.Context
import android.os.Looper
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import com.kkabi.comicviewer.core.NovelJson
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.source.BrowserRequirement
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.net.SocketTimeoutException
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * core 쪽 [DynamicDomCollector] 참고 구현(§2.2) — 호출 안에서만 WebView를 만들고 **끝나면 바로 정리**한다.
 *
 * - [applicationContext]만 들고 있고 Activity·WebView를 필드나 정적 변수에 붙잡지 않는다.
 * - `finally`에서 순서대로 `stopLoading()` → 부모에서 `removeView()` → `removeJavascriptInterface()` →
 *   `destroy()`를 한다.
 * - 페이지가 Cloudflare·캡차·DDoS-Guard 차단 표식을 보이면 자동으로 풀지 않고 [DynamicCollectResult.Blocked]로 알린다.
 * - ui는 `ui/dig/WebViewDomCollector`로 바꿔 끼울 수 있고, 이 구현을 그대로 써도 된다.
 */
class EphemeralWebViewDomCollector(context: Context) : DynamicDomCollector {

    /** applicationContext만 보관한다(Activity 아님). */
    private val appContext: Context = context.applicationContext

    override suspend fun collect(request: DynamicCollectRequest): DynamicCollectResult {
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            collectOnMain(request)
        } else {
            withContext(Dispatchers.Main.immediate) { collectOnMain(request) }
        }
    }

    @SuppressLint("SetJavaScriptEnabled", "JavascriptInterface")
    private suspend fun collectOnMain(request: DynamicCollectRequest): DynamicCollectResult {
        if (request.pageUrl.isBlank()) {
            return DynamicCollectResult.Failed(
                ErrorClassifier.unsupportedSite(url = request.pageUrl, causeCode = "INVALID_URL")
            )
        }
        val webView = WebView(appContext)
        val done = AtomicBoolean(false)
        val resumeOnce = java.util.concurrent.atomic.AtomicReference<((DynamicCollectResult) -> Unit)?>(null)

        fun complete(payload: String) {
            if (!done.compareAndSet(false, true)) return
            val result = parsePayload(payload, request.pageUrl)
            resumeOnce.get()?.invoke(result)
        }

        try {
            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = true
            webView.settings.loadsImagesAutomatically = true
            webView.visibility = android.view.View.INVISIBLE
            webView.layoutParams = ViewGroup.LayoutParams(1, 1)
            webView.addJavascriptInterface(
                object : Any() {
                    @JavascriptInterface
                    fun onResult(payload: String?) {
                        complete(payload ?: "")
                    }
                },
                BRIDGE_NAME
            )
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    super.onPageFinished(view, url)
                    view?.evaluateJavascript(scrollScript(request), null)
                }

                override fun onReceivedError(view: WebView?, req: WebResourceRequest?, error: WebResourceError?) {
                    super.onReceivedError(view, req, error)
                    if (req?.isForMainFrame == true && !done.get()) {
                        val desc = error?.description?.toString() ?: "WebView 오류"
                        complete("{\"error\":${NovelJson.quote(desc)}}")
                    }
                }
            }
            val collection = withTimeoutOrNull(COLLECT_TIMEOUT_MS) {
                suspendCancellableCoroutine<DynamicCollectResult> { cont ->
                    resumeOnce.set { value -> if (cont.isActive) cont.resume(value) }
                    webView.loadUrl(request.pageUrl)
                }
            }
            if (collection != null) return collection
            return DynamicCollectResult.Failed(
                ErrorClassifier.classifyThrowable(
                    SocketTimeoutException("WebView DOM 수집 시간 초과"),
                    url = request.pageUrl
                )
            )
        } catch (cancelled: CancellationException) {
            return DynamicCollectResult.Cancelled
        } finally {
            cleanup(webView)
        }
    }

    /** URL 목록을 얻은 직후 WebView 정리 — stopLoading · 부모에서 제거 · 인터페이스 제거 · destroy. */
    private fun cleanup(webView: WebView) {
        runCatching { webView.stopLoading() }
        runCatching {
            val parent = webView.parent
            if (parent is ViewGroup) parent.removeView(webView)
        }
        runCatching { webView.removeJavascriptInterface(BRIDGE_NAME) }
        runCatching {
            webView.webChromeClient = null
            webView.webViewClient = WebViewClient()
            webView.clearHistory()
        }
        runCatching { webView.destroy() }
    }

    private fun parsePayload(payload: String, pageUrl: String): DynamicCollectResult {
        val map = runCatching { NovelJson.parse(payload) }.getOrNull() as? Map<*, *>
            ?: return DynamicCollectResult.Failed(
                ErrorClassifier.parseOrEmpty(url = pageUrl, causeCode = "DOM_PARSE")
            )
        (map["error"] as? String)?.takeIf { it.isNotBlank() }?.let { message ->
            return DynamicCollectResult.Failed(
                ErrorClassifier.classifyThrowable(SocketTimeoutException(message), url = pageUrl)
            )
        }
        val marker = (map["marker"] as? String)?.lowercase()?.takeIf { it.isNotBlank() }
        if (marker != null) {
            val error = ErrorClassifier.classifyHtml(marker, pageUrl, fallbackCauseCode = "BLOCKED")
            val blockedError = if (error.category == ViewerErrorCategory.PARSE_OR_EMPTY) {
                ErrorClassifier.classifyHttp(403, pageUrl, bodyHint = marker)
            } else error
            return DynamicCollectResult.Blocked(browserChallengeFor(pageUrl, blockedError), blockedError)
        }
        val urls = (map["urls"] as? List<*>)?.mapNotNull { (it as? String)?.trim()?.takeIf(String::isNotEmpty) }.orEmpty()
        val displayed = (map["displayedCount"] as? Number)?.toInt() ?: urls.size
        val scrolls = (map["scrolls"] as? Number)?.toInt() ?: 0
        val title = (map["title"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        return DynamicCollectResult.Collected(urls, displayed, scrolls, title)
    }

    private fun scrollScript(request: DynamicCollectRequest): String {
        val markers = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS.joinToString(",") { NovelJson.quote(it) }
        val initialWait = request.initialWaitMs.coerceIn(0L, 10_000L)
        val pause = request.scrollPauseMs.coerceIn(0L, 5_000L)
        val maxScrolls = request.maxScrolls.coerceIn(0, 200)
        val settle = request.settleRounds.coerceIn(1, 10)
        val expected = request.expectedCount ?: 0
        return """
            (function(){
              var MAX=$maxScrolls, SETTLE=$settle, PAUSE=$pause, EXPECTED=$expected;
              var MARKERS=[$markers];
              function detectBlocked(){
                var text=((document.title||"")+" "+((document.body&&document.body.innerText)||"").slice(0,4000)).toLowerCase();
                for(var i=0;i<MARKERS.length;i++){ if(text.indexOf(MARKERS[i])>=0) return MARKERS[i]; }
                return null;
              }
              function collect(){
                var out=[]; var imgs=document.querySelectorAll('img');
                for(var i=0;i<imgs.length;i++){
                  var s=imgs[i].currentSrc||imgs[i].src||imgs[i].getAttribute('data-src')||'';
                  if(!s) continue;
                  for(var j=0;j<imgs[i].attributes.length;j++){
                    var a=imgs[i].attributes[j];
                    if(a.name.indexOf('data-')===0 && /\.(webp|jpe?g|png|gif)(\?|$)/i.test(a.value)) s=a.value;
                  }
                  out.push(s);
                }
                return out;
              }
              var last=-1, same=0, steps=0;
              function step(){
                var marker=detectBlocked();
                if(marker){ KkabiDom.onResult(JSON.stringify({marker:marker})); return; }
                var urls=collect(); steps++;
                if(urls.length===last) same++; else same=0;
                last=urls.length;
                var enough = EXPECTED>0 && urls.length>=EXPECTED;
                if(steps<=MAX && same<SETTLE && !enough){
                  window.scrollBy(0, Math.max(window.innerHeight*0.9, 600));
                  setTimeout(step, PAUSE);
                } else {
                  KkabiDom.onResult(JSON.stringify({urls:urls, displayedCount:urls.length, scrolls:steps, title:document.title||null}));
                }
              }
              setTimeout(step, $initialWait);
            })();
        """.trimIndent()
    }

    companion object {
        const val BRIDGE_NAME = "KkabiDom"
        const val COLLECT_TIMEOUT_MS = 60_000L
    }
}
