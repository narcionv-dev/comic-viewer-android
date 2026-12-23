package com.kkabi.comicviewer.ui.translation

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.translation.PageTranslationStatus
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.theme.HudOutline
import com.kkabi.comicviewer.ui.theme.HudScrim

/**
 * 상단 HUD의 번역 표시 방식 알약(원문 / 번역 / 이미지).
 * 누르면 다음 방식으로 돈다. 번역이 꺼져 있으면 보이지 않는다(설정 시트에서 켠다).
 */
@Composable
fun TranslationModePill(
    mode: TranslationMode,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val active = mode != TranslationMode.ORIGINAL
    val label = TranslationUiStrings.modePill(mode)
    val description = TranslationUiStrings.modePillDescription(mode)
    Surface(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = description, onClick = onClick)
            .semantics { contentDescription = description },
        shape = CircleShape,
        color = if (active) Coral400.copy(alpha = 0.85f) else Color.White.copy(alpha = 0.12f),
        contentColor = if (active) Color(0xFF1A0B05) else Color.White
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/**
 * 작은 비차단 진행 상태 배지(OCR 분석 중... / 번역 중... / 이미지 복원 중... / 완료 / 모델 미설치 · 눌러서 받기).
 *
 * 화면 가운데를 가리지 않는 작은 알약이며, 모델 미설치일 때만 눌러서 내려받기를 시작할 수 있다.
 * 터치가 필요한건 모델 미설치 배지뿐이고 나머지는 입력을 받지 않는다.
 */
@Composable
fun TranslationStatusBadge(
    status: PageTranslationStatus?,
    downloadingModel: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val text = TranslationUiModels.badgeText(status, downloadingModel) ?: return
    val running = TranslationUiModels.isBadgeRunning(status, downloadingModel)
    val actionable = TranslationUiModels.isBadgeActionable(status) && !downloadingModel
    val base = modifier
        .heightIn(min = 28.dp)
        .clip(CircleShape)
        .let { if (actionable) it.clickable(onClick = onClick) else it }
        .semantics { contentDescription = text }
    Surface(
        modifier = base,
        shape = CircleShape,
        color = if (actionable) Coral400.copy(alpha = 0.92f) else HudScrim,
        contentColor = if (actionable) Color(0xFF1A0B05) else Color.White,
        border = if (actionable) null else BorderStroke(1.dp, HudOutline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (running) {
                CircularProgressIndicator(
                    modifier = Modifier.size(11.dp),
                    strokeWidth = 1.5.dp,
                    color = if (actionable) Color(0xFF1A0B05) else Coral400
                )
                Spacer(Modifier.width(6.dp))
            }
            Text(
                text = text,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (actionable) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}
