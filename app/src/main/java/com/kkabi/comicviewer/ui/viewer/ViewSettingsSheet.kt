package com.kkabi.comicviewer.ui.viewer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.home.modeShortLabel
import com.kkabi.comicviewer.ui.i18n.UiStrings

/**
 * 뷰어의 보기 설정 시트.
 *
 * 읽기 모드는 알약이 미끄러지는 탭([PillTabRow])으로 고르고, 고른 모드의 설명을 바로 아래에 보여 준다.
 * 반반모드 방향·화면 회전·완독 표시도 같은 자리에서 바꾼다.
 * 모드와 방향은 기본값으로도 저장돼 다음에 열 때 그 모드로 시작한다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSettingsSheet(
    strings: UiStrings,
    mode: ReaderMode,
    order: HalfOrder,
    rotation: Rotation,
    isFinished: Boolean,
    onMode: (ReaderMode) -> Unit,
    onOrder: (HalfOrder) -> Unit,
    onRotation: (Rotation) -> Unit,
    onToggleFinished: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val modes = ReaderMode.entries

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = strings.viewSettings,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = strings.close)
                }
            }

            SectionLabel(strings.readingMode)
            PillTabRow(
                labels = modes.map { modeShortLabel(it, strings) },
                selectedIndex = modes.indexOf(mode).coerceAtLeast(0),
                onSelect = { index -> onMode(modes[index]) },
                height = 42.dp
            )
            Text(
                text = modeHint(mode, strings),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            if (mode == ReaderMode.SPLIT) {
                Spacer(Modifier.height(2.dp))
                SectionLabel(strings.splitDirection)
                PillChoiceGrid(
                    options = HalfOrder.entries,
                    selected = order,
                    onSelect = onOrder,
                    columns = 2,
                    label = { value -> if (value == HalfOrder.RL) strings.splitRtl else strings.splitLtr }
                )
            }

            Spacer(Modifier.height(2.dp))
            SectionLabel(strings.rotation)
            PillTabRow(
                labels = Rotation.entries.map { "${it.degrees}°" },
                selectedIndex = Rotation.entries.indexOf(rotation).coerceAtLeast(0),
                onSelect = { index -> onRotation(Rotation.entries[index]) },
                height = 42.dp
            )

            Spacer(Modifier.height(6.dp))
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(onClick = onToggleFinished),
                shape = RoundedCornerShape(16.dp),
                color = if (isFinished) {
                    colors.tertiary.copy(alpha = 0.18f)
                } else {
                    colors.surfaceVariant.copy(alpha = 0.5f)
                }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = strings.markFinished,
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleSmall,
                        color = colors.onSurface
                    )
                    if (isFinished) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = strings.finishedBadge,
                            tint = colors.tertiary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
            Text(
                text = strings.readerHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )
        }
    }
}

private fun modeHint(mode: ReaderMode, strings: UiStrings): String = when (mode) {
    ReaderMode.WEBTOON -> strings.modeWebtoonHint
    ReaderMode.SINGLE -> strings.modeSingleHint
    ReaderMode.DOUBLE -> strings.modeDoubleHint
    ReaderMode.SPLIT -> strings.modeSplitHint
}
