package com.kkabi.comicviewer.ui.browser

import android.content.Context
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.webkit.CookieManager
import android.webkit.DownloadListener
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 브라우저 탭 하나의 상태. [webView]는 홈 화면보다 오래 살아 있어(앱 루트가 들고 있다)
 * 다른 탭에 갔다 돌아오거나 뷰어를 읽다 돌아와도 보던 페이지가 그대로 있다.
 */
class BrowserState(internal val webView: WebView) {

    /** 주소 입력창의 글자. 탭을 오가도 남는다. */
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

    /** 지금 페이지를 뷰어로 넘긴다. 열 페이지가 없으면 false. */
    fun currentPageUrl(): String? = webView.url?.takeIf { BrowserUrl.isAllowed(it) }

    /**
     * 지금 화면의 **렌더링된 HTML**을 읽어 [onResult]로 넘긴다.
     *
     * 자바스크립트로 본문을 그리는 사이트(SPA)는 서버 원본 HTML에 본문이 없어 core 추출기가 실패한다.
     * 브라우저 탭의 WebView는 이미 그린 화면이 있으므로, `document.documentElement.outerHTML`을 받아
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
            if (delivered) return
            delivered = true
            timeoutRunnable?.let { handler.removeCallbacks(it) }
            onResult(url, html)
        }

        val timeout = Runnable { deliver(null) }
        timeoutRunnable = timeout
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

    internal fun destroy() {
        runCatching {
            webView.stopLoading()
            webView.loadUrl("about:blank")
            webView.destroy()
        }
    }
}

/**
 * 브라우저 탭의 WebView를 만든다. 설정은 한 번만 적용하면 [BrowserState]가 계속 들고 있는다.
 *
 * - 자바스크립트·DOM 저장소·쿠키(서드파티 포함)는 켠다 — 만화 사이트 대부분이 필요로 한다.
 * - 파일·콘텐츠 접근과 혼합 콘텐츠는 막는다(로컬 파일을 읽거나 http 페이지에 https 자원을 섞지 않는다).
 * - 새 창 열기(`target=_blank`)는 끄고, `intent:`·`market:`·`tel:` 같은 스킴은 WebView 안에서 열지 않는다
 *   (외부 앱이 저절로 실행되지 않게). 내려받기도 무시한다.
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

/**
 * 홈의 다섯 번째 탭 — 작은 브라우저.
 *
 * 주소를 넣어 만화·소설 사이트를 앱 안에서 둘러보고, 보던 페이지에서 "뷰어로 열기"(만화) 또는
 * "소설로 열기"([onOpenInNovel])를 누르면 각자의 추출 경로로 넘겨 준다. 소설 버튼은 소설 화면에서만
 * 보여 주도록 [onOpenInNovel]이 null이면 감춘다.
 *
 * "소설로 열기"는 주소와 함께 **화면에 그려진 HTML**도 넘긴다. SPA 사이트는 서버 원본에 본문이 없어
 * core 추출기가 실패하지만, 브라우저가 그린 DOM에는 본문이 있기 때문이다(캡처 결과가 없으면 null).
 * 페이지를 열지 못하면 [notice]로 "이 페이지는 열 수 없어요"를 보여 준다.
 */
@Composable
fun BrowserTab(
    state: BrowserState,
    strings: UiStrings,
    notice: String?,
    onOpenInReader: (String) -> Unit,
    onOpenInNovel: ((url: String, renderedHtml: String?) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    var readerNotice by remember { mutableStateOf<String?>(null) }
    // 렌더링 HTML을 읽는 동안 버튼을 두 번 누르지 않게 잠근다.
    var capturingNovel by remember { mutableStateOf(false) }

    // 브라우저 탭이 보이는 동안만: WebView가 뒤로 갈 수 있으면 기기 뒤로 가기를 WebView가 맡는다.
    BackHandler(enabled = state.canGoBack) { state.goBack() }

    fun openInReader() {
        val url = state.currentPageUrl()
        if (url == null) {
            readerNotice = strings.browserCannotOpen
            return
        }
        readerNotice = null
        onOpenInReader(url)
    }

    fun openInNovel() {
        val open = onOpenInNovel ?: return
        val url = state.currentPageUrl()
        if (url == null) {
            readerNotice = strings.browserCannotOpen
            return
        }
        if (capturingNovel) return
        readerNotice = null
        capturingNovel = true
        state.captureRenderedHtml { capturedUrl, html ->
            capturingNovel = false
            // 캡처 도중 페이지가 바뀌었을 수 있으니, 캡처가 돌려준 주소를 우선한다.
            open(capturedUrl ?: url, html)
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // 주소 줄: 뒤로 · 앞으로 · 새로고침 · 주소 · 열기
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BrowserIconButton(
                enabled = state.canGoBack,
                label = strings.browserBack,
                onClick = { state.goBack() }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            BrowserIconButton(
                enabled = state.canGoForward,
                label = strings.browserForward,
                onClick = { state.goForward() }
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(2.dp))
            BrowserIconButton(
                enabled = state.currentUrl != null,
                label = strings.browserReload,
                onClick = { state.reload() }
            ) {
                Icon(
                    imageVector = Icons.Filled.Refresh,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
            Spacer(Modifier.width(4.dp))
            OutlinedTextField(
                value = state.address,
                onValueChange = { state.address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall,
                placeholder = {
                    Text(
                        text = strings.browserUrlPlaceholder,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                shape = RoundedCornerShape(14.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { state.open(state.address, strings) }),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.outlineVariant,
                    focusedContainerColor = colors.surface.copy(alpha = 0.75f),
                    unfocusedContainerColor = colors.surface.copy(alpha = 0.45f),
                    cursorColor = colors.primary
                )
            )
            Spacer(Modifier.width(4.dp))
            Box(
                modifier = Modifier
                    .heightIn(min = 44.dp)
                    .clip(CircleShape)
                    .background(colors.primary)
                    .clickable { state.open(state.address, strings) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = strings.open,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = colors.onPrimary,
                    maxLines = 1
                )
            }
        }

        Spacer(Modifier.height(6.dp))

        // 사이트 이름 + 뷰어로 열기(상단)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = state.pageTitle.ifBlank { BrowserUrl.hostOf(state.currentUrl) },
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(6.dp))
            OpenInReaderPill(
                label = strings.browserOpenInReader,
                enabled = state.currentUrl != null,
                onClick = { openInReader() }
            )
        }

        (notice ?: state.notice ?: readerNotice)?.let { message ->
            Spacer(Modifier.height(6.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.errorContainer.copy(alpha = 0.35f)
            ) {
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(colors.surface)
        ) {
            AndroidView(
                factory = { state.webView },
                modifier = Modifier.fillMaxSize()
            )

            if (state.currentUrl == null) {
                // 아직 아무 페이지도 열지 않았을 때의 안내(WebView 위에 겹쳐 그린다).
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = strings.browserEmptyTitle,
                        style = MaterialTheme.typography.titleMedium,
                        color = colors.onSurface
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = strings.browserEmptyBody,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                }
            }

            if (state.loading) {
                LinearProgressIndicator(
                    progress = { state.progress.coerceIn(0, 100) / 100f },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .align(Alignment.TopCenter),
                    color = colors.primary,
                    trackColor = colors.surfaceVariant
                )
            }

            // 떠 있는 열기 버튼: 소설로 열기(있을 때) + 뷰어로 열기.
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (onOpenInNovel != null) {
                    OpenInReaderPill(
                        label = if (capturingNovel) strings.browserCaptureBody else strings.browserOpenInNovel,
                        enabled = state.currentUrl != null && !capturingNovel,
                        onClick = { openInNovel() },
                        subdued = true
                    )
                }
                OpenInReaderPill(
                    label = strings.browserOpenInReader,
                    enabled = state.currentUrl != null,
                    onClick = { openInReader() }
                )
            }
        }
    }

    // 상태가 바뀌면 WebView 쪽 알림을 새로 읽는다(뒤로/앞으로 가능 여부는 WebView가 알려 준다).
}

/** 브라우저 툴바의 원형 아이콘 버튼. */
@Composable
private fun BrowserIconButton(
    enabled: Boolean,
    label: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(colors.surfaceVariant.copy(alpha = if (enabled) 0.55f else 0.25f))
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        CompositionLocalProvider(
            LocalContentColor provides
                if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.35f)
        ) {
            content()
        }
    }
}

/** "뷰어로 열기" 알약 버튼. [subdued]면 보조 동작(소설로 열기)으로 한 단계 흐리게 그린다. */
@Composable
private fun OpenInReaderPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    subdued: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        !enabled -> colors.surfaceVariant.copy(alpha = 0.5f)
        subdued -> colors.surface.copy(alpha = 0.92f)
        else -> colors.primary
    }
    val content = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.6f)
        subdued -> colors.primary
        else -> colors.onPrimary
    }
    Surface(
        modifier = modifier
            .heightIn(min = 40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (enabled && !subdued) null else BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
        }
    }
}
