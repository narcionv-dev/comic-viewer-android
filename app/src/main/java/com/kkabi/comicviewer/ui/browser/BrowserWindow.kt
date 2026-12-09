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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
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
import com.kkabi.comicviewer.ui.i18n.UiStrings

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
            BrowserTopBar(state = state, strings = strings, onClose = onClose)

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                AndroidView(
                    factory = { state.webView },
                    modifier = Modifier.fillMaxSize(),
                    // 창을 닫을 때 WebView를 부모에서 떼어 둔다(다시 열 때 그대로 붙일 수 있게).
                    // destroy는 하지 않는다 — 페이지·뒤로 가기 기록이 남아 있어야 한다.
                    onRelease = { view ->
                        (view.parent as? android.view.ViewGroup)?.removeView(view)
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

/** 창 위쪽의 컴팩트한 도구 줄: 닫기 · 뒤로 · 앞으로 · 새로고침 · 주소 · 열기. */
@Composable
private fun BrowserTopBar(
    state: BrowserState,
    strings: UiStrings,
    onClose: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(start = 2.dp, end = 6.dp, top = 2.dp, bottom = 4.dp),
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

/** 도구 줄의 작은 원형 아이콘 버튼(36dp — 화면을 조금이라도 더 WebView에 내준다). */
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
            .size(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = imageVector,
            contentDescription = null,
            modifier = Modifier.size(17.dp),
            tint = if (enabled) colors.onSurfaceVariant else colors.onSurfaceVariant.copy(alpha = 0.3f)
        )
    }
}

/** 주소창. 높이 36dp로 눌러 두어 도구 줄이 얇다(OutlinedTextField 기본 높이 56dp보다 작다). */
@Composable
private fun AddressField(
    state: BrowserState,
    strings: UiStrings,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.height(36.dp),
        shape = CircleShape,
        color = colors.surfaceVariant.copy(alpha = 0.45f)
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

/** 창 안의 작은 알약 버튼(열기·뷰어로 열기·소설로 열기). */
@Composable
private fun BrowserPill(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    subdued: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        !enabled -> colors.surfaceVariant.copy(alpha = 0.5f)
        subdued -> colors.surface.copy(alpha = 0.95f)
        else -> colors.primary
    }
    val content = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.6f)
        subdued -> colors.primary
        else -> colors.onPrimary
    }
    Surface(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = CircleShape,
        color = container,
        contentColor = content,
        border = if (enabled && !subdued) null else BorderStroke(1.dp, colors.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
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
