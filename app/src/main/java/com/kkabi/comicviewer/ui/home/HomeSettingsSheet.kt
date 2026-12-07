package com.kkabi.comicviewer.ui.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.PillTabRow
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode

/**
 * 홈의 설정 시트. 테마·언어·기본 읽기 모드·반반모드 방향을 앱 안에서 바로 바꾸고 저장한다.
 * 바꾼 값은 [ReaderViewModel.settings]를 통해 앱 전체(테마·문장)에 즉시 반영된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSettingsSheet(vm: ReaderViewModel, onDismiss: () -> Unit) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
                    text = strings.settings,
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface
                )
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = strings.close)
                }
            }

            SectionLabel(strings.theme)
            PillChoiceGrid(
                options = ThemeMode.entries,
                selected = vm.settings.themeMode,
                onSelect = vm::setThemeMode,
                columns = 3,
                label = { mode ->
                    when (mode) {
                        ThemeMode.SYSTEM -> strings.themeSystem
                        ThemeMode.LIGHT -> strings.themeLight
                        ThemeMode.DARK -> strings.themeDark
                    }
                }
            )

            Spacer(Modifier.height(2.dp))
            SectionLabel(strings.defaultMode)
            PillTabRow(
                labels = ReaderMode.entries.map { modeShortLabel(it, strings) },
                selectedIndex = ReaderMode.entries.indexOf(vm.settings.defaultMode).coerceAtLeast(0),
                onSelect = { index -> vm.setDefaultMode(ReaderMode.entries[index]) },
                height = 42.dp
            )
            Text(
                text = modeLabel(vm.settings.defaultMode, strings),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )

            Spacer(Modifier.height(2.dp))
            SectionLabel(strings.splitDirection)
            PillChoiceGrid(
                options = HalfOrder.entries,
                selected = vm.settings.splitOrder,
                onSelect = vm::setSplitOrder,
                columns = 2,
                label = { order ->
                    if (order == HalfOrder.RL) strings.splitRtl else strings.splitLtr
                }
            )

            Spacer(Modifier.height(2.dp))
            SectionLabel(strings.language)
            PillChoiceGrid(
                options = AppLanguage.entries,
                selected = vm.settings.language,
                onSelect = vm::setLanguage,
                columns = 2,
                label = { language ->
                    if (language == AppLanguage.EN) strings.languageEn else strings.languageKo
                }
            )

            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = if (vm.settings.language == AppLanguage.EN) "Hide tiny images" else "작은 아이콘·배너 숨기기",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface
                )
                Switch(
                    checked = vm.settings.hideSmallImages,
                    onCheckedChange = { vm.setHideSmallImages(it) }
                )
            }

            Text(
                text = strings.settingsHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
    }
}

/** 보기 모드의 긴 이름. 홈과 뷰어가 같은 문장을 쓴다. */
fun modeLabel(mode: ReaderMode, strings: UiStrings): String = when (mode) {
    ReaderMode.WEBTOON -> strings.modeWebtoon
    ReaderMode.SINGLE -> strings.modeSingle
    ReaderMode.DOUBLE -> strings.modeDouble
    ReaderMode.SPLIT -> strings.modeSplit
}

/** 알약 탭에 들어가는 짧은 모드 이름. */
fun modeShortLabel(mode: ReaderMode, strings: UiStrings): String = when (mode) {
    ReaderMode.WEBTOON -> strings.modeShortWebtoon
    ReaderMode.SINGLE -> strings.modeShortSingle
    ReaderMode.DOUBLE -> strings.modeShortDouble
    ReaderMode.SPLIT -> strings.modeShortSplit
}
