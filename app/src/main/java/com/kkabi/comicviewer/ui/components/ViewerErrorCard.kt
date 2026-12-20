package com.kkabi.comicviewer.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.ui.error.ErrorUiModel
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim

/**
 * P0-2 오류 안내 카드 — 원인별 제목·설명·추천 행동과 행동 버튼을 한 카드에 그린다.
 *
 * - 제목·원인 설명·추천 행동: [ErrorUiModel]이 [com.kkabi.comicviewer.core.error.ViewerError]의
 *   `category`·`scope`에 맞춰 고른 한국어 문구.
 * - 「다시 시도」: `retryable == true`일 때만.
 * - 「브라우저로 열기」: `suggestsBrowser || isBlocked`(또는 UI가 허용한 미지원 사이트 폴백)이고
 *   [ErrorUiModel.browserUrl]이 http(s) 검증을 통과했을 때만. 누르면 그 주소를 기존 브라우저 창으로 연다.
 * - 「진단 요약 복사」: 경로·키가 가려진 [ErrorUiModel.diagnostics]를 클립보드에 넘긴다.
 * - 권장 대기 시간(`suggestedWaitMs > 0`)이 있으면 "약 N초 후 재시도 권장"을 함께 보여 준다.
 *
 * [dark]가 true면 뷰어 HUD 위에 얹는 어두운 색을 쓴다(테마와 무관한 고정값).
 * 복사·브라우저 열기 같은 Android 동작은 부르는 화면이 콜백으로 처리한다(이 카드는 상태를 갖지 않는다).
 */
@Composable
fun ViewerErrorCard(
    model: ErrorUiModel,
    onRetry: () -> Unit,
    onOpenBrowser: (String) -> Unit,
    onCopyDiagnostics: (String) -> Unit,
    modifier: Modifier = Modifier,
    detail: String? = null,
    onClose: (() -> Unit)? = null,
    dark: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val titleColor = if (dark) Color.White else colors.error
    val bodyColor = if (dark) Color.White.copy(alpha = 0.82f) else colors.onSurface
    val recColor = if (dark) Color.White.copy(alpha = 0.72f) else colors.onSurfaceVariant
    val accent = if (dark) Coral400 else colors.error
    val detailColor = if (dark) Color.White.copy(alpha = 0.5f) else colors.onSurfaceVariant.copy(alpha = 0.8f)

    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = if (dark) HudScrim else colors.errorContainer.copy(alpha = 0.35f),
        border = BorderStroke(1.dp, if (dark) HudOutline else colors.error.copy(alpha = 0.25f))
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = model.title,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = titleColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = model.description,
                style = MaterialTheme.typography.bodySmall,
                color = bodyColor,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (model.recommendation.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = model.recommendation,
                    style = MaterialTheme.typography.bodySmall,
                    color = recColor,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
            }
            model.retryWaitText?.let { waitText ->
                Spacer(Modifier.height(6.dp))
                Text(
                    text = waitText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = accent,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (!detail.isNullOrBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = detailColor,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            val hasBrowser = model.showBrowser && model.browserUrl != null
            if (model.showRetry || hasBrowser) {
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (model.showRetry) {
                        ErrorActionButton(
                            label = model.retryLabel,
                            onClick = onRetry,
                            primary = !hasBrowser,
                            dark = dark
                        )
                    }
                    val browserUrl = model.browserUrl
                    if (model.showBrowser && browserUrl != null) {
                        ErrorActionButton(
                            label = model.browserLabel,
                            onClick = { onOpenBrowser(browserUrl) },
                            primary = true,
                            dark = dark
                        )
                    }
                }
            }

            if (model.showCopy || onClose != null) {
                Spacer(Modifier.height(if (model.showRetry || hasBrowser) 4.dp else 8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (model.showCopy) {
                        ErrorActionButton(
                            label = model.copyLabel,
                            onClick = { onCopyDiagnostics(model.diagnostics) },
                            primary = false,
                            dark = dark
                        )
                    }
                    if (onClose != null) {
                        Spacer(Modifier.width(4.dp))
                        ErrorActionButton(
                            label = model.closeLabel,
                            onClick = onClose,
                            primary = false,
                            dark = dark
                        )
                    }
                }
            }
        }
    }
}

/** 카드 안의 작은 알약 버튼(40dp 이상 — 좁은 화면에서도 누르기 쉽게). */
@Composable
private fun ErrorActionButton(
    label: String,
    onClick: () -> Unit,
    primary: Boolean,
    dark: Boolean
) {
    val colors = MaterialTheme.colorScheme
    val background = when {
        primary && dark -> Coral400
        primary -> colors.error
        dark -> Color.White.copy(alpha = 0.12f)
        else -> colors.onSurface.copy(alpha = 0.08f)
    }
    val content = when {
        primary && dark -> Color(0xFF1A1012)
        primary -> colors.onError
        dark -> Color.White
        else -> colors.onSurface
    }
    Surface(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = background,
        contentColor = content
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = if (primary) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}
