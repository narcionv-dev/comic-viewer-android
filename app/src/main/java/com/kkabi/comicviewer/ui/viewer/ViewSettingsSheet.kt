package com.kkabi.comicviewer.ui.viewer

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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.HalfOrder
import com.kkabi.comicviewer.core.dig.DigQueueSnapshot
import com.kkabi.comicviewer.core.translation.TranslationModelStatus
import com.kkabi.comicviewer.core.translation.TranslationSettings
import com.kkabi.comicviewer.ui.translation.TranslationSettingsSection
import com.kkabi.comicviewer.ui.components.ModeGlyph
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.components.SheetHeader
import com.kkabi.comicviewer.ui.components.ToggleRow
import com.kkabi.comicviewer.ui.dig.DigQueueActionRow
import com.kkabi.comicviewer.ui.dig.DigQueueEntryRow
import com.kkabi.comicviewer.ui.home.modeHint
import com.kkabi.comicviewer.ui.home.modeLabel
import com.kkabi.comicviewer.ui.home.modeShortLabel
import com.kkabi.comicviewer.ui.i18n.DigUiStrings
import com.kkabi.comicviewer.ui.i18n.ReaderUiStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import kotlin.math.roundToInt

/**
 * 뷰어의 보기 설정 시트.
 *
 * - 읽기 모드 4종은 페이지가 놓이는 모양(도해)과 설명을 함께 보여 주는 카드로 고른다.
 * - 반반모드 방향(좌→우 / 우→좌), 화면 회전(0·90·180·270), 완독 표시를 같은 자리에서 바꾼다.
 * - 화면 방향(자동·세로 고정·가로 고정)은 기기 화면을 붙잡아 두는 설정이다(본문을 돌리는 「화면 회전」과 다르다).
 * - 화면 선명화(끔·약함·보통·강함)는 고른 즉시 뷰어 그림에 적용된다(Android 13+).
 * - 화면 꺼짐 방지·탭 존 안내·작은 이미지 숨김은 읽는 동안의 불편을 줄이는 스위치다.
 * - P2-1 리더 UX: 세로 웹툰의 「자동 스크롤」(켜기·속도 3단계), 페이지 모드의 「터치 영역」 프리셋
 *   (기본·좌우 넓게·상하·한 손), 모든 모드의 「야간 색온도」(0% = 오버레이 없음, 원본 그대로).
 * - 모드·방향·회전과 P2-1 설정은 저장돼 다음 화를 열거나 앱을 다시 켜도 같은 값으로 시작한다.
 *   (읽기 모드는 홈 설정의 "기본 읽기 모드"를 덮어쓰지 않고 이번 실행 동안만 이어진다.
 *   자동 스크롤 켜짐 상태만 예외로 회차마다 꺼진 상태로 시작한다.)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ViewSettingsSheet(
    strings: UiStrings,
    mode: ReaderMode,
    order: HalfOrder,
    rotation: Rotation,
    orientation: ScreenOrientation,
    isFinished: Boolean,
    keepScreenOn: Boolean,
    tapZoneGuide: Boolean,
    hideSmallImages: Boolean,
    sharpening: SharpeningLevel,
    autoScroll: Boolean,
    autoScrollSpeed: AutoScrollSpeed,
    tapZonePreset: TapZonePreset,
    nightWarmth: Int,
    onMode: (ReaderMode) -> Unit,
    onOrder: (HalfOrder) -> Unit,
    onRotation: (Rotation) -> Unit,
    onOrientation: (ScreenOrientation) -> Unit,
    onToggleFinished: () -> Unit,
    onToggleKeepScreenOn: (Boolean) -> Unit,
    onToggleTapZoneGuide: (Boolean) -> Unit,
    onToggleHideSmallImages: (Boolean) -> Unit,
    onSharpening: (SharpeningLevel) -> Unit,
    onToggleAutoScroll: (Boolean) -> Unit,
    onAutoScrollSpeed: (AutoScrollSpeed) -> Unit,
    onTapZonePreset: (TapZonePreset) -> Unit,
    onNightWarmth: (Int) -> Unit,
    onDismiss: () -> Unit,
    digSnapshot: DigQueueSnapshot? = null,
    onAddToDigQueue: (() -> Unit)? = null,
    onOpenDigQueue: (() -> Unit)? = null,
    // 일본어 번역 설정 구역(람다가 null이면 구역을 그리지 않는다 — 기존 호출 불변).
    translationSettings: TranslationSettings? = null,
    translationModel: TranslationModelStatus? = null,
    translationModelBusy: Boolean = false,
    onTranslationChange: ((TranslationSettings) -> Unit)? = null,
    onTranslationDownloadModel: (() -> Unit)? = null,
    onTranslationDeleteModel: (() -> Unit)? = null
) {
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
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            SheetHeader(
                title = strings.viewSettings,
                onClose = onDismiss,
                closeDescription = strings.close
            )

            SectionLabel(strings.readingMode)
            ReaderMode.entries.chunked(2).forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    row.forEach { item ->
                        ModeCard(
                            mode = item,
                            selected = item == mode,
                            strings = strings,
                            onClick = { onMode(item) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(2 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text(
                text = "${modeLabel(mode, strings)} · ${modeHint(mode, strings)}",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            Text(
                text = strings.modeStaysForSession,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )

            if (mode == ReaderMode.SPLIT) {
                SectionLabel(strings.splitDirection)
                PillChoiceGrid(
                    options = HalfOrder.entries,
                    selected = order,
                    onSelect = onOrder,
                    columns = 2,
                    label = { value -> if (value == HalfOrder.RL) strings.splitRtl else strings.splitLtr }
                )
            }

            SectionLabel(strings.rotation)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Rotation.entries.forEach { item ->
                    RotationChip(
                        rotation = item,
                        selected = item == rotation,
                        onClick = { onRotation(item) },
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            // 화면 방향: 기기 화면을 붙잡아 두는 설정이다. 고른 즉시 뷰어에 반영되고, 뷰어를 닫으면 자동으로 돌아간다.
            SectionLabel(strings.screenOrientation)
            PillChoiceGrid(
                options = ScreenOrientation.entries,
                selected = orientation,
                onSelect = onOrientation,
                columns = 3,
                label = { value -> orientationLabel(value, strings) }
            )
            Text(
                text = strings.orientationHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            if (mode == ReaderMode.WEBTOON) {
                // P2-1 자동 스크롤: 세로 웹툰에서만 의미가 있다. 켜짐 상태는 회차마다 초기화된다.
                SectionLabel(ReaderUiStrings.autoScroll)
                ToggleRow(
                    title = ReaderUiStrings.autoScrollToggle,
                    hint = ReaderUiStrings.autoScrollHint,
                    checked = autoScroll,
                    onCheckedChange = onToggleAutoScroll
                )
                Text(
                    text = ReaderUiStrings.autoScrollSpeed,
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
                PillChoiceGrid(
                    options = AutoScrollSpeed.entries,
                    selected = autoScrollSpeed,
                    onSelect = onAutoScrollSpeed,
                    columns = 3,
                    label = { speed -> ReaderUiStrings.autoScrollSpeedLabel(speed) }
                )
            } else {
                // P2-1 터치 영역 프리셋: 페이지 모드(가로 1장·2장·반반)에서만 의미가 있다.
                SectionLabel(ReaderUiStrings.tapZones)
                PillChoiceGrid(
                    options = TapZonePreset.entries,
                    selected = tapZonePreset,
                    onSelect = onTapZonePreset,
                    columns = 2,
                    label = { preset -> ReaderUiStrings.tapZoneLabel(preset) }
                )
                Text(
                    text = ReaderUiStrings.tapZoneHint(tapZonePreset),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                )
                Text(
                    text = ReaderUiStrings.tapZonesHint,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            SectionLabel(strings.appearance)
            ToggleRow(
                title = strings.keepScreenOn,
                hint = strings.keepScreenOnHint,
                checked = keepScreenOn,
                onCheckedChange = onToggleKeepScreenOn
            )
            ToggleRow(
                title = strings.tapZoneGuide,
                hint = strings.tapZoneGuideHint,
                checked = tapZoneGuide,
                onCheckedChange = onToggleTapZoneGuide
            )
            ToggleRow(
                title = strings.hideSmallImages,
                hint = strings.hideSmallImagesHint,
                checked = hideSmallImages,
                onCheckedChange = onToggleHideSmallImages
            )

            // P2-1 야간 색온도: 0%면 오버레이를 아예 그리지 않아 원본 그대로다.
            SectionLabel(ReaderUiStrings.nightWarmth)
            val warmth = nightWarmth.coerceIn(0, ReaderUxModel.NIGHT_WARMTH_MAX)
            Text(
                text = ReaderUiStrings.nightWarmthValue(warmth),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 4.dp)
            )
            Slider(
                value = warmth.toFloat(),
                onValueChange = { value ->
                    onNightWarmth(value.roundToInt().coerceIn(0, ReaderUxModel.NIGHT_WARMTH_MAX))
                },
                valueRange = 0f..ReaderUxModel.NIGHT_WARMTH_MAX.toFloat(),
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = ReaderUiStrings.nightWarmthSliderDescription
                        stateDescription = ReaderUiStrings.nightWarmthState(warmth)
                    },
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = colors.outlineVariant.copy(alpha = 0.5f)
                )
            )
            Text(
                text = ReaderUiStrings.nightWarmthHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp)
            )

            // 화면 선명화: 고른 즉시 뷰어 그림에 반영된다(이미지를 다시 받지 않고 GPU에서 처리).
            SectionLabel(strings.imageSharpening)
            PillChoiceGrid(
                options = SharpeningLevel.entries,
                selected = sharpening,
                onSelect = onSharpening,
                columns = 2,
                label = { level -> sharpeningLabel(level, strings) }
            )
            Text(
                text = strings.sharpeningHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            if (translationSettings != null && onTranslationChange != null) {
                Spacer(Modifier.height(4.dp))
                TranslationSettingsSection(
                    settings = translationSettings,
                    modelStatus = translationModel,
                    modelBusy = translationModelBusy,
                    onSettingsChange = onTranslationChange,
                    onDownloadModel = { onTranslationDownloadModel?.invoke() },
                    onDeleteModel = { onTranslationDeleteModel?.invoke() }
                )
            }

            Spacer(Modifier.height(2.dp))
            if (onAddToDigQueue != null) {
                // P1 영속 저장 큐 — 지금 화를 넣거나 큐 상태를 확인한다(기존 저장 칩·묶음 저장은 그대로).
                SectionLabel(DigUiStrings.queueTitle)
                DigQueueActionRow(label = DigUiStrings.addCurrentChapter, onClick = onAddToDigQueue)
                if (digSnapshot != null && onOpenDigQueue != null) {
                    DigQueueEntryRow(snapshot = digSnapshot, onClick = onOpenDigQueue)
                }
            }
            FinishedRow(
                label = strings.markFinished,
                finished = isFinished,
                badge = strings.finishedBadge,
                onClick = onToggleFinished
            )
            Text(
                text = strings.readerHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
        }
    }
}

/** 읽기 모드 카드. 위에 페이지 도해, 아래에 이름과 한 줄 설명. */
@Composable
private fun ModeCard(
    mode: ReaderMode,
    selected: Boolean,
    strings: UiStrings,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceVariant.copy(alpha = 0.4f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "modeCardBg"
    )
    Surface(
        modifier = modifier
            .height(92.dp)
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
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ModeGlyph(
                    mode = mode,
                    modifier = Modifier.size(20.dp),
                    tint = if (selected) colors.primary else colors.onSurfaceVariant
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = modeShortLabel(mode, strings),
                    style = MaterialTheme.typography.titleSmall,
                    color = if (selected) colors.primary else colors.onSurface,
                    maxLines = 1
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = modeHint(mode, strings),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 2
            )
        }
    }
}

/** 회전 한 칸. 화살표를 실제 각도만큼 돌려 보여 준다. */
@Composable
private fun RotationChip(
    rotation: Rotation,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary.copy(alpha = 0.14f) else colors.surfaceVariant.copy(alpha = 0.4f),
        animationSpec = spring(dampingRatio = 0.8f, stiffness = Spring.StiffnessMediumLow),
        label = "rotationChipBg"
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
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Refresh,
                contentDescription = null,
                tint = if (selected) colors.primary else colors.onSurfaceVariant,
                modifier = Modifier
                    .size(18.dp)
                    .rotate(rotation.degrees.toFloat())
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = "${rotation.degrees}°",
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) colors.primary else colors.onSurfaceVariant
            )
        }
    }
}

/** 완독 표시 한 줄. 이미 완독이면 체크가 보인다. */
@Composable
private fun FinishedRow(
    label: String,
    finished: Boolean,
    badge: String,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(onClick = onClick),
        shape = shape,
        color = if (finished) colors.tertiary.copy(alpha = 0.16f) else colors.surfaceVariant.copy(alpha = 0.4f),
        border = BorderStroke(
            width = 1.dp,
            color = if (finished) colors.tertiary.copy(alpha = 0.5f) else colors.outlineVariant.copy(alpha = 0.5f)
        )
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface
            )
            if (finished) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = badge,
                    tint = colors.tertiary,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}
