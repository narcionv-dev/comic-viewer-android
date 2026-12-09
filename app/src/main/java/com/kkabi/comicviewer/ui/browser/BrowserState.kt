package com.kkabi.comicviewer.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 브라우저 창 하나의 상태. [webView]는 홈 화면보다 오래 살아 있어(앱 루트가 들고 있다)
 * 창을 닫았다 다시 열거나 뷰어를 읽다 돌아와도 보던 페이지가 그대로 있다.
 *
 * 파괴는 [destroy]가 맡는다. `WebView`를 그냥 `destroy()`만 하면 페이지 메모리와 이 상태를
 * 가리키는 콜백이 남을 수 있어서, [BrowserTeardown]의 순서대로 정리한다(실제 앱 종료·리셋 때 한 번).
 */
class BrowserState internal constructor(internal val webView: WebView) {

    /** 주소 입력창의 글자. 창을 닫았다 열어도 남는다. */
    var address by mutableStateOf("")

    /** 지금 열려 있는 페이지 주소(아직 아무 것도 열지 않았으면 null). */
    var currentUrl by mutableStateOf<String?>(null)

    /** 페이지 제목(툴바에 사이트 이름과 함께 보여 준다). */
    var pageTitle by mutableStateOf("")

    var canGoBack by mutableStateOf(false)
        private set

    var canGoForward by mutableStateOf(false)
        private set

    var loading by mutableStateOf(false)
        private set

    var progress by mutableIntStateOf(0)
        private set

    /** 마지막 실패·입력 오류 안내(화면이 그대로 보여 준다). */
    var notice by mutableStateOf<String?>(null)

    /** 정리 절차(한 번만 실행). */
    private val teardown = BrowserTeardown(WebViewTeardownHandle(webView))

    /**
     * `captureRenderedHtml`이 걸어 둔 시간 제한 콜백.
     * 창을 닫거나 WebView를 정리할 때 지운다 — 안 지우면 핸들러가 화면 람다를 붙들고 있는다.
     */
    private var pendingCapture: Runnable? = null

    /** 정리된 뒤인지. 정리 후에는 늦게 도착한 캡처 콜백도 화면을 건드리지 않는다. */
    @Volatile
    private var destroyed = false

    /** 주소창에 넣은 값으로 페이지를 연다. 열지 못했으면 안내 문구를 돌려준다. */
    fun open(raw: String, strings: UiStrings): BrowserUrlResult {
        val result = BrowserUrl.normalize(raw)
        when (result) {
            is BrowserUrlResult.Ok -> {
                notice = null
                address = result.url
                webView.loadUrl(result.url)
            }

            BrowserUrlResult.Empty -> notice = strings.openEmpty
            BrowserUrlResult.BlockedScheme -> notice = strings.browserBadScheme
            BrowserUrlResult.Invalid -> notice = strings.browserInvalidUrl
        }
        return result
    }

    fun reload() {
        notice = null
        webView.reload()
    }

    fun goBack() {
        if (webView.canGoBack()) webView.goBack()
    }

    fun goForward() {
        if (webView.canGoForward()) webView.goForward()
    }

    /** 지금 페이지를 뷰어로 넘긴다. 열 페이지가 없으면 null. */
    fun currentPageUrl(): String? = webView.url?.takeIf { BrowserUrl.isAllowed(it) }

    /**
     * 지금 화면의 **렌더링된 HTML**을 읽어 [onResult]로 넘긴다.
     *
     * 자바스크립트로 본문을 그리는 사이트(SPA)는 서버 원본 HTML에 본문이 없어 core 추출기가 실패한다.
     * 브라우저 창의 WebView는 이미 그린 화면이 있으므로, `document.documentElement.outerHTML`을 받아
     * 소설 파서(core `NovelExtractor.parseHtml`)에 넘긴다.
     *
     * 결과는 JSON 문자열 리터럴로 오므로 [RenderedHtml.decodeJsString]으로 되돌린다.
     * [RenderedHtml.CAPTURE_TIMEOUT_MS] 안에 결과가 없으면 `html = null`로 한 번만 알린다
     * (부르는 쪽이 core 추출로 넘어가 막히지 않게). [onResult]는 메인 스레드에서 불린다.
     */
    fun captureRenderedHtml(onResult: (url: String?, html: String?) -> Unit) {
        val url = currentPageUrl()
        val handler = Handler(Looper.getMainLooper())
        var delivered = false
        var timeoutRunnable: Runnable? = null

        fun deliver(html: String?) {
            if (delivered || destroyed) return
            delivered = true
            timeoutRunnable?.let { handler.removeCallbacks(it) }
            pendingCapture = null
            onResult(url, html)
        }

        val timeout = Runnable { deliver(null) }
        timeoutRunnable = timeout
        pendingCapture = timeout
        handler.postDelayed(timeout, RenderedHtml.CAPTURE_TIMEOUT_MS)
        val start = {
            try {
                webView.evaluateJavascript(RenderedHtml.CAPTURE_SCRIPT) { raw ->
                    deliver(RenderedHtml.decodeJsString(raw))
                }
            } catch (error: Throwable) {
                // 꺼진 WebView·메인 스레드가 아닌 호출 등 — 캡처 없이 넘어간다.
                deliver(null)
            }
        }
        if (Looper.myLooper() == Looper.getMainLooper()) start() else webView.post(start)
    }

    /** 걸어 둔 캡처 시간 제한만 취소한다(창을 닫았을 때). */
    fun cancelPendingCapture() {
        pendingCapture?.let { timeout ->
            Handler(Looper.getMainLooper()).removeCallbacks(timeout)
        }
        pendingCapture = null
    }

    internal fun update(url: String?) {
        val next = url?.takeIf { it.isNotBlank() && !it.startsWith("about:", true) }
        if (next != null) {
            currentUrl = next
            address = next
        }
        pageTitle = webView.title.orEmpty()
        canGoBack = webView.canGoBack()
        canGoForward = webView.canGoForward()
    }

    internal fun setLoading(value: Boolean) {
        loading = value
        if (value) progress = 0
    }

    internal fun setProgress(value: Int) {
        progress = value.coerceIn(0, 100)
    }

    /** 이 상태를 다 쓸 때(앱 종료·화면 재생성) 한 번. 두 번 불러도 안전하다. */
    internal fun destroy() {
        destroyed = true
        cancelPendingCapture()
        teardown.destroy()
    }
}

/**
 * `WebView`를 [BrowserWebViewHandle]로 옮겨 주는 어댑터.
 * 파괴 순서·예외 처리는 [BrowserTeardown]이 맡고, 여기서는 WebView API만 부른다.
 */
private class WebViewTeardownHandle(private val webView: WebView) : BrowserWebViewHandle {

    override fun stopLoading() {
        webView.stopLoading()
    }

    override fun loadBlank() {
        webView.loadUrl("about:blank")
    }

    override fun clearHistory() {
        webView.clearHistory()
    }

    override fun clearCallbacks() {
        // 이 상태(BrowserState)를 가리키는 클라이언트·리스너를 아무 것도 하지 않는 것으로 바꾼다.
        webView.webViewClient = WebViewClient()
        webView.webChromeClient = WebChromeClient()
        webView.setDownloadListener(null)
        webView.setOnLongClickListener(null)
    }

    override fun removeChildViews() {
        webView.removeAllViews()
    }

    override fun detachFromParent() {
        (webView.parent as? ViewGroup)?.removeView(webView)
    }

    override fun destroy() {
        webView.destroy()
    }
}

/**
 * 브라우저 창의 WebView를 만든다. 설정은 한 번만 적용하면 [BrowserState]가 계속 들고 있는다.
 *
 * - 자바스크립트·DOM 저장소·쿠키(서드파티 포함)는 켠다 — 만화 사이트 대부분이 필요로 한다.
 * - 파일·콘텐츠 접근과 혼합 콘텐츠는 막는다(로컬 파일을 읽거나 http 페이지에 https 자원을 섞지 않는다).
 * - 새 창 열기(`target=_blank`)는 끄고, `intent:`·`market:`·`tel:` 같은 스킴은 WebView 안에서 열지 않는다
 *   (외부 앱이 저절로 실행되지 않게). 내려받기도 무시한다.
 *
 * 컨텍스트는 화면(Activity)의 것을 그대로 쓴다. `applicationContext`로 만들면 앱 컨텍스트가
 * WebView 안에 남지 않아 좋지만, `window.alert`·`confirm` 다이얼로그와 글자 선택 ActionMode가
 * 창 토큰(Activity)을 필요로 해 일부 사이트에서 멈추거나 튕긴다. 그래서 컨텍스트 대신 **파괴 절차**로
 * 누수를 막는다([BrowserTeardown] — 화면이 사라질 때 `destroy()`까지 반드시 부른다).
 */
fun createBrowserState(context: Context): BrowserState {
    val webView = WebView(context)
    val state = BrowserState(webView)

    webView.settings.apply {
        javaScriptEnabled = true
        domStorageEnabled = true
        allowFileAccess = false
        allowContentAccess = false
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        setSupportMultipleWindows(false)
        javaScriptCanOpenWindowsAutomatically = false
        setGeolocationEnabled(false)
        useWideViewPort = true
        loadWithOverviewMode = true
    }

    CookieManager.getInstance().apply {
        setAcceptCookie(true)
        setAcceptThirdPartyCookies(webView, true)
    }

    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            // true를 돌려주면 WebView가 열지 않는다 — http/https만 안에서 연다.
            return !BrowserUrl.isAllowed(request.url?.toString())
        }

        override fun onPageStarted(view: WebView, url: String?, favicon: Bitmap?) {
            state.update(url)
            state.setLoading(true)
        }

        override fun onPageFinished(view: WebView, url: String?) {
            state.update(url)
            state.setLoading(false)
            state.setProgress(100)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String?, isReload: Boolean) {
            state.update(url)
        }

        override fun onReceivedError(
            view: WebView,
            request: WebResourceRequest,
            error: WebResourceError
        ) {
            if (!request.isForMainFrame) return
            val description = error.description?.toString().orEmpty()
            state.notice = description.ifBlank { null }
            state.setLoading(false)
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            state.setProgress(newProgress)
        }
    }

    // 내려받기는 막는다(외부 앱 자동 실행·저장하지 않음).
    webView.setDownloadListener(DownloadListener { _, _, _, _, _ -> })

    return state
}
