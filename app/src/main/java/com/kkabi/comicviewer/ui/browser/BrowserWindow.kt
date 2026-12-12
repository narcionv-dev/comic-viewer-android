package com.kkabi.comicviewer.ui.browser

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.kkabi.comicviewer.ui.i18n.UiStrings

/** 위 도구 줄이 최소한 이만큼은 차지한다(상태바 여백은 이 위에 더 붙는다). 누르기 좋게 52dp. */
private val TopBarMinHeight = 52.dp

/**
 * 홈의 **브라우저** 칸을 눌렀을 때 화면을 덮는 큰 브라우저 창.
 *
 * 탭 안에 갇히지 않고 위의 홈 머리말·주소 카드·알약 탭을 모두 가리므로, 만화를 찾는 동안
 * [android.webkit.WebView]가 세로·가로를 최대한 넓게 쓴다(좌우 패딩 0).
 *
 * 위쪽 줄은 닫기 · 뒤로 · 앞으로 · 새로고침 · 주소창 · 열기만, 아래에는 "뷰어로 열기"(와 소설 구역이면
 * "소설로 열기")만 떠 있는 알약으로 둔다. WebView 인스턴스는 [BrowserState]가 들고 있어 창을 닫았다
 * 다시 열어도 보던 페이지·주소·뒤로 가기 기록이 그대로다.
 *
 * **그리기 순서**: WebView는 Compose가 그리는 화면이 아니라 안드로이드 View라서, 레이아웃이 어긋나면
 * 자기 칸을 벗어나 위 도구 줄까지 덮어 버린다(v1.0.49에서 주소창이 통째로 가려졌다). 그래서
 *   1. 도구 줄에는 [zIndex] 1을 주어 **웹 화면보다 나중에**(= 위에) 그리게 하고,
 *   2. 도구 줄 배경은 비치지 않는 불투명 [Surface]로 깔고,
 *   3. WebView를 담는 칸에는 [clipToBounds]를 걸어 칸 밖으로는 절대 그려지지 않게 한다.
 * 세 가지를 함께 두어 어느 한 곳이 어긋나도 도구 줄은 항상 보인다.
 *
 * 시스템 뒤로 가기는 [BrowserState.canGoBack]이면 웹페이지 뒤로, 더 갈 곳이 없으면 창을 닫는다.
 */
@Composable
fun BrowserWindow(
    state: BrowserState,
    strings: UiStrings,
    notice: String?,
    onClose: () -> Unit,
    onOpenInReader: (String) -> Unit,
    onOpenInNovel: ((url: String, renderedHtml: String?) -> Unit)? = null
) {
    val colors = MaterialTheme.colorScheme
    var readerNotice by remember { mutableStateOf<String?>(null) }
    // 렌더링 HTML을 읽는 동안 버튼을 두 번 누르지 않게 잠근다.
    var capturingNovel by remember { mutableStateOf(false) }

    // 웹페이지가 뒤로 갈 수 있으면 웹 뒤로, 아니면 이 창을 닫아 홈의 직전 탭으로 돌아간다.
    BackHandler {
        if (state.canGoBack) state.goBack() else onClose()
    }

    // 페이지를 다 그릴 때마다 브라우저 쿠키를 디스크로 확정한다. 차단 페이지를 통과한 직후
    // 다운로드가 같은 세션을 보게 하려면 창을 닫을 때만 기다릴 수 없다.
    LaunchedEffect(state.currentUrl, state.loading) {
        if (!state.loading && state.currentUrl != null) DownloadSession.flush()
    }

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

    Surface(modifier = Modifier.fillMaxSize(), color = colors.background) {
        Column(modifier = Modifier.fillMaxSize()) {
            // 도구 줄을 웹 화면보다 위 레이어에 둔다(zIndex 1) — WebView가 위로 넘쳐 그려도 가려지지 않는다.
            BrowserTopBar(
                state = state,
                strings = strings,
                onClose = onClose,
                modifier = Modifier.zIndex(1f)
            )

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    // WebView가 자기 칸(도구 줄 아래) 밖으로 절대 그려지지 않게 자른다.
                    .clipToBounds()
                    .background(colors.background)
            ) {
                AndroidView(
                    factory = {
                        // WebView는 하드웨어 가속으로 그리면서 자기 칸(레이아웃 경계)을 넘어
                        // 창 전체를 덮어 그리는 경우가 있다(v1.0.49: 위 도구 줄이 통째로 가려짐).
                        // WebView 자신의 외곽선에 맞춰 그리기를 잘라 두면 칸 밖으로 새지 않는다.
                        val webView = state.webView
                        webView.outlineProvider = object : android.view.ViewOutlineProvider() {
                            override fun getOutline(target: android.view.View, outline: android.graphics.Outline) {
                                outline.setRect(0, 0, target.width, target.height)
                            }
                        }
                        webView.clipToOutline = true
                        webView
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        // Compose 쪽에서도 한 번 더 자른다(칸 밖으로 그리는 것을 막는 이중 안전장치).
                        .clipToBounds(),
                    // 창을 닫을 때 WebView를 부모에서 떼어 둔다(다시 열 때 그대로 붙일 수 있게).
                    // destroy는 하지 않는다 — 페이지·뒤로 가기 기록이 남아 있어야 한다.
                    onRelease = { viewToRelease ->
                        (viewToRelease.parent as? android.view.ViewGroup)?.removeView(viewToRelease)
                    }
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
                            color = colors.onSurface,
                            textAlign = TextAlign.Center
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = strings.browserEmptyBody,
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }

                (notice ?: state.notice ?: readerNotice)?.let { message ->
                    Surface(
                        modifier = Modifier
                            .align(Alignment.TopCenter)
                            .padding(horizontal = 10.dp, vertical = 8.dp)
                            .fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = colors.errorContainer.copy(alpha = 0.9f)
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
                        .navigationBarsPadding()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onOpenInNovel != null) {
                        BrowserPill(
                            label = if (capturingNovel) strings.browserCaptureBody else strings.browserOpenInNovel,
                            enabled = state.currentUrl != null && !capturingNovel,
                            onClick = { openInNovel() },
                            subdued = true
                        )
                    }
                    BrowserPill(
                        label = strings.browserOpenInReader,
                        enabled = state.currentUrl != null,
                        onClick = { openInReader() }
                    )
                }
            }
        }
    }
}

/**
 * 창 위쪽의 도구 줄: 닫기 · 뒤로 · 앞으로 · 새로고침 · 주소 · 열기.
 *
 * 배경은 비치지 않는 불투명 [Surface]다 — 아래에 깔린 WebView가 어떤 색이든 주소창과 버튼이 또렷하게
 * 보이도록. 아이콘·주소창·열기 알약은 모두 이 배경 대비(onSurface / surface / primary)로 그린다.
 */
@Composable
private fun BrowserTopBar(
    state: BrowserState,
    strings: UiStrings,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.fillMaxWidth(),
        // 불투명: 아래 WebView가 비쳐 보이지 않는다.
        color = colors.surfaceContainerHigh,
        contentColor = colors.onSurface,
        shadowElevation = 2.dp
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .heightIn(min = TopBarMinHeight)
                .padding(start = 2.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ToolbarIcon(
                imageVector = Icons.Filled.Close,
                label = strings.close,
                onClick = onClose
            )
            ToolbarIcon(
                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                label = strings.browserBack,
                enabled = state.canGoBack,
                onClick = { state.goBack() }
            )
            ToolbarIcon(
                imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                label = strings.browserForward,
                enabled = state.canGoForward,
                onClick = { state.goForward() }
            )
            ToolbarIcon(
                imageVector = Icons.Filled.Refresh,
                label = strings.browserReload,
                enabled = state.currentUrl != null,
                onClick = { state.reload() }
            )
            Spacer(Modifier.width(2.dp))
            AddressField(
                state = state,
                strings = strings,
                modifier = Modifier.weight(1f)
            )
            Spacer(Modifier.width(6.dp))
            BrowserPill(
                label = strings.open,
                enabled = state.address.isNotBlank(),
                onClick = { state.open(state.address, strings) }
            )
        }
    }
}

/** 도구 줄의 원형 아이콘 버튼(40dp — 누르기 좋게, 화면은 WebView에 최대한 내준다). */
@Composable
private fun ToolbarIcon(
    imageVector: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            // 쓸 수 있는 아이콘은 또렷하게(onSurface), 못 쓰는 아이콘만 흐리게.
            tint = if (enabled) colors.onSurface else colors.onSurface.copy(alpha = 0.38f)
        )
    }
}

/**
 * 주소창. 테두리가 있는 불투명 알약이라 다크·라이트 어디서나 입력칸이 뚜렷하게 보인다.
 * 높이는 40dp로 눌러 둔다(도구 줄이 얇아야 WebView가 넓다).
 */
@Composable
private fun AddressField(
    state: BrowserState,
    strings: UiStrings,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(40.dp),
        shape = CircleShape,
        // 배경이 되는 도구 줄(surfaceContainerHigh)과 확실히 갈리도록 surface + 테두리.
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicTextField(
                value = state.address,
                onValueChange = { state.address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(color = colors.onSurface),
                cursorBrush = SolidColor(colors.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { state.open(state.address, strings) }),
                decorationBox = { innerTextField ->
                    Box(contentAlignment = Alignment.CenterStart) {
                        if (state.address.isEmpty()) {
                            Text(
                                text = strings.browserUrlPlaceholder,
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }
}

/**
 * 창 안의 작은 알약 버튼(열기·뷰어로 열기·소설로 열기).
 *
 * 주 동작은 primary로 꽉 채우고, 보조·비활성 알약도 **불투명 surface + 테두리**를 둬서
 * 웹페이지 위에 떠 있어도 형태가 뚜렷하다.
 */
@Composable
private fun BrowserPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    subdued: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val filled = enabled && !subdued
    val container = if (filled) colors.primary else colors.surface
    val content = when {
        !enabled -> colors.onSurface.copy(alpha = 0.38f)
        filled -> colors.onPrimary
        else -> colors.onSurface
    }
    Surface(
        modifier = Modifier
            .height(40.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (filled) null else BorderStroke(1.dp, if (enabled) colors.outline else colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 13.dp),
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
