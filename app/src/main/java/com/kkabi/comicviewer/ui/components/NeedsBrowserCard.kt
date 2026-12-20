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
import com.kkabi.comicviewer.ui.i18n.ErrorUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim
import com.kkabi.comicviewer.ui.viewer.NeedsBrowserHint

/**
 * 「브라우저로 한 번 열어 주세요」 안내 카드.
 *
 * 코어가 차단(Cloudflare·캡차·DDoS Guard) 페이지를 만나면 자동으로 우회하지 않고
 * [NeedsBrowserHint]로 알려 준다. 이 카드는 사용자에게 그 사실을 알리고, 브라우저에서
 * **직접 통과**하게 한 뒤 같은 화를 다시 저장하도록 잇는다(캡차 자동 풀이는 하지 않는다).
 *
 * 버튼은 세 가지다.
 * - 「브라우저로 열기」: 차단당한 주소를 앱 안 브라우저 창으로 연다.
 * - 「다시 저장」: 브라우저를 이미 통과했거나 창을 닫았을 때, 지금 화를 바로 다시 받는다
 *   (다른 화의 문제면 숨긴다 — 그 화를 열어 저장해야 한다).
 * - 「닫기」: 안내만 접는다. 같은 문제면 토큰이 같아 다시 띄우지 않는다(화면이 기억한다).
 *
 * 뷰어 HUD 위에 얹으므로 색은 테마와 무관한 고정값([HudScrim]·[HudOutline]·[Coral400])을 쓴다.
 */
@Composable
fun NeedsBrowserCard(
    hint: NeedsBrowserHint,
    onOpenBrowser: () -> Unit,
    onRetry: () -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
    diagnostics: String? = null,
    onCopyDiagnostics: ((String) -> Unit)? = null
) {
    val strings = LocalStrings.current
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = HudScrim,
        border = BorderStroke(1.dp, HudOutline),
        shadowElevation = 6.dp
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Filled.Warning,
                    contentDescription = null,
                    tint = Coral400,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    text = strings.needsBrowserTitle,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (hint.host.isBlank()) {
                    hint.message
                } else {
                    strings.needsBrowserBody.format(hint.host)
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.82f),
                maxLines = 4,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CardAction(
                    label = strings.needsBrowserOpen,
                    onClick = onOpenBrowser,
                    primary = true
                )
                if (hint.canRetryHere) {
                    CardAction(
                        label = strings.needsBrowserRetry,
                        onClick = onRetry,
                        primary = false
                    )
                }
                if (diagnostics == null) {
                    Spacer(Modifier.weight(1f))
                    CardAction(
                        label = strings.close,
                        onClick = onDismiss,
                        primary = false
                    )
                }
            }
            if (diagnostics != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (onCopyDiagnostics != null) {
                        CardAction(
                            label = ErrorUiStrings.copyDiagnostics,
                            onClick = { onCopyDiagnostics(diagnostics) },
                            primary = false
                        )
                        Spacer(Modifier.width(6.dp))
                    }
                    CardAction(
                        label = strings.close,
                        onClick = onDismiss,
                        primary = false
                    )
                }
            }
        }
    }
}

/** 카드 안의 작은 알약 버튼(44dp 높이 — 어두운 화면 위에서도 누르기 쉽게). */
@Composable
private fun CardAction(
    label: String,
    onClick: () -> Unit,
    primary: Boolean
) {
    Surface(
        modifier = Modifier
            .heightIn(min = 40.dp)
            .clip(RoundedCornerShape(50))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(50),
        color = if (primary) Coral400 else Color.White.copy(alpha = 0.12f),
        contentColor = if (primary) Color(0xFF1A0B0B) else Color.White
    ) {
        Text(
            text = label,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1
        )
    }
}
