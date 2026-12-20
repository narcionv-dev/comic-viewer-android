package com.kkabi.comicviewer.ui.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.ui.ReaderViewModel
import com.kkabi.comicviewer.ui.components.ModeGlyph
import com.kkabi.comicviewer.ui.components.DownloadSettingsSection
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.components.SheetHeader
import com.kkabi.comicviewer.ui.components.ThemeSwatch
import com.kkabi.comicviewer.ui.components.ToggleRow
import com.kkabi.comicviewer.ui.dig.DigQueueEntryRow
import com.kkabi.comicviewer.ui.i18n.AppLanguage
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.theme.Ink900
import com.kkabi.comicviewer.ui.theme.Ink100
import com.kkabi.comicviewer.ui.theme.Paper50
import com.kkabi.comicviewer.ui.theme.ThemeMode
import com.kkabi.comicviewer.ui.viewer.ReaderMode

/**
 * 홈의 설정 시트. 테마·언어·기본 읽기 모드·반반모드 방향·화면 유지 옵션을 앱 안에서 바로 바꾸고 저장한다.
 * 바꾼 값은 [ReaderViewModel.settings]를 통해 앱 전체(테마·문장)에 즉시 반영된다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeSettingsSheet(
    vm: ReaderViewModel,
    onDismiss: () -> Unit,
    onOpenDigQueue: () -> Unit = {}
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    // 전체 백업을 복원하면 주소·설정이 바뀔 수 있어, 주소 구역을 다시 읽게 만드는 열쇠다.
    var restoreRevision by remember { mutableStateOf(0) }
    val digSnapshot by vm.digSnapshot.collectAsState()

    // 시트를 열 때마다 저장된 저장 속도를 다시 읽어, 다른 곳에서 바뀐 값도 그대로 보여 준다.
    LaunchedEffect(Unit) { vm.refreshDownloadConfig() }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surfaceContainer
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SheetHeader(
                title = strings.settings,
                onClose = onDismiss,
                closeDescription = strings.close
            )

            // 주소 4개(소설 사이트·회차 API·쿡마나·K만화) 변경, 소설/쿡마나 웹 열기,
            // 주소 백업·복원, Firecrawl 스위치·API 키 설정 (localapi 1.0.82 기준선).
            // 주소 저장·복원으로 origin이 바뀌면 대기 중인 저장 큐 항목에 도메인 변경 안내를 띄운다.
            key(restoreRevision) { ApiSettingsSection(onOriginChanged = vm::onApiOriginChanged) }

            // P0-1 전체 데이터 백업·복원(ZIP, SAF). 위 '주소 설정 백업'(텍스트)과 달리
            // 즐겨찾기·보관함·이어보기·최근 기록·화면 설정·주소를 함께 담는다.
            BackupSection(
                onRestored = {
                    restoreRevision++
                    vm.reloadAfterBackup()
                    // 전체 백업의 api_urls로 주소가 바뀌었을 수 있다 → 큐 도메인 변경 안내.
                    vm.onApiOriginChanged()
                }
            )

            SectionLabel(strings.theme)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ThemeMode.entries.forEach { mode ->
                    ThemeOption(
                        mode = mode,
                        selected = vm.settings.themeMode == mode,
                        label = when (mode) {
                            ThemeMode.SYSTEM -> strings.themeSystem
                            ThemeMode.LIGHT -> strings.themeLight
                            ThemeMode.DARK -> strings.themeDark
                        },
                        onClick = { vm.setThemeMode(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            SectionLabel(strings.defaultMode)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReaderMode.entries.take(2).forEach { mode ->
                    ModeOption(
                        mode = mode,
                        selected = vm.settings.defaultMode == mode,
                        strings = strings,
                        onClick = { vm.setDefaultMode(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ReaderMode.entries.drop(2).forEach { mode ->
                    ModeOption(
                        mode = mode,
                        selected = vm.settings.defaultMode == mode,
                        strings = strings,
                        onClick = { vm.setDefaultMode(mode) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }
            Text(
                text = modeHint(vm.settings.defaultMode, strings),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )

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

            SectionLabel(strings.language)
            PillChoiceGrid(
                options = AppLanguage.entries,
                selected = vm.settings.language,
                onSelect = vm::setLanguage,
                columns = 3,
                label = { language ->
                    when (language) {
                        AppLanguage.KO -> strings.languageKo
                        AppLanguage.EN -> strings.languageEn
                        AppLanguage.ZH -> strings.languageZh
                    }
                }
            )

            SectionLabel(strings.appearance)
            ToggleRow(
                title = strings.keepScreenOn,
                hint = strings.keepScreenOnHint,
                checked = vm.settings.keepScreenOn,
                onCheckedChange = vm::setKeepScreenOn
            )
            ToggleRow(
                title = strings.tapZoneGuide,
                hint = strings.tapZoneGuideHint,
                checked = vm.settings.tapZoneGuide,
                onCheckedChange = vm::setTapZoneGuide
            )
            ToggleRow(
                title = strings.hideSmallImages,
                hint = strings.hideSmallImagesHint,
                checked = vm.settings.hideSmallImages,
                onCheckedChange = vm::setHideSmallImages
            )
            // 다 본 저장 회차를 기기에서 지워 공간을 비우는 스위치(기본 켜짐).
            ToggleRow(
                title = strings.autoDelete,
                hint = strings.autoDeleteHint,
                checked = vm.autoDeleteOn,
                onCheckedChange = vm::setAutoDeleteChapters
            )

            // 저장 속도(동시성·초당 요청). 코어의 kkabi_download에 저장되고 다음 저장부터 적용된다.
            DownloadSettingsSection(
                config = vm.downloadConfig,
                onGlobalConcurrencyChange = { value ->
                    vm.updateDownloadConfig(globalConcurrency = value)
                },
                onHostConcurrencyChange = { value ->
                    vm.updateDownloadConfig(hostConcurrency = value)
                },
                onHostRequestsPerSecondChange = { rate ->
                    vm.updateDownloadConfig(hostRequestsPerSecond = rate)
                }
            )

            // P1 영속 다운로드 큐 — 요약·배지를 보여 주고 누르면 큐 시트를 연다.
            SectionLabel(DigUiStrings.queueTitle)
            DigQueueEntryRow(snapshot = digSnapshot, onClick = onOpenDigQueue)

            Text(
                text = strings.settingsHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp, start = 4.dp)
            )
        }
    }
}

/** 테마 한 칸. 지금 고른 테마의 종이빛·잉크빛을 견본으로 보여 준다. */
@Composable
private fun ThemeOption(
    mode: ThemeMode,
    selected: Boolean,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        targetValue = if (selected) {
            colors.primary.copy(alpha = 0.14f)
        } else {
            colors.surfaceVariant.copy(alpha = 0.4f)
        },
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "themeOptionBg"
    )
    Surface(
        modifier = modifier
            .height(76.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = container,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            ThemeSwatch(
                light = if (mode == ThemeMode.DARK) Ink900 else Paper50,
                dark = Ink900,
                split = mode == ThemeMode.SYSTEM,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.height(6.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (selected) colors.primary else colors.onSurfaceVariant
            )
        }
    }
}

/** 읽기 모드 한 칸. 페이지가 놓이는 모양을 그려 글자 없이도 구분되게 한다. */
@Composable
private fun ModeOption(
    mode: ReaderMode,
    selected: Boolean,
    strings: UiStrings,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        targetValue = if (selected) {
            colors.primary.copy(alpha = 0.14f)
        } else {
            colors.surfaceVariant.copy(alpha = 0.4f)
        },
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "modeOptionBg"
    )
    Surface(
        modifier = modifier
            .height(64.dp)
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = container,
        border = BorderStroke(
            width = if (selected) 1.5.dp else 1.dp,
            color = if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.6f)
        )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier.size(24.dp),
                contentAlignment = Alignment.Center
            ) {
                ModeGlyph(
                    mode = mode,
                    modifier = Modifier.size(22.dp),
                    tint = if (selected) colors.primary else colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = modeShortLabel(mode, strings),
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) colors.primary else colors.onSurface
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

/** 모드의 설명. 홈 설정과 뷰어 보기 설정이 같은 문장을 쓴다. */
fun modeHint(mode: ReaderMode, strings: UiStrings): String = when (mode) {
    ReaderMode.WEBTOON -> strings.modeWebtoonHint
    ReaderMode.SINGLE -> strings.modeSingleHint
    ReaderMode.DOUBLE -> strings.modeDoubleHint
    ReaderMode.SPLIT -> strings.modeSplitHint
}
