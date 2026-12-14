package com.kkabi.comicviewer.ui.novel

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.components.SheetHeader
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import com.kkabi.comicviewer.ui.i18n.UiStrings
import com.kkabi.comicviewer.ui.theme.Coral400
import com.kkabi.comicviewer.ui.viewer.ScreenOrientation
import com.kkabi.comicviewer.ui.viewer.orientationLabel
import kotlin.math.roundToInt

/**
 * 소설 리더의 읽기 설정 시트.
 *
 * 읽기 방식(스크롤·페이지), 배경(밝게·세피아·어둡게), 글자 크기(14~26sp), 줄 간격(1.4~2.2배),
 * 여백(12~40dp)을 바꾸면 바로 아래 미리보기와 본문에 함께 반영되고, 값은 [NovelSettingsStore]에 저장된다.
 * 화면 방향(자동·세로 고정·가로 고정)은 기기 화면을 붙잡아 두는 설정으로, 만화 뷰어와 같은 값을 쓴다.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NovelSettingsSheet(
    settings: NovelReaderSettings,
    orientation: ScreenOrientation,
    onReadMode: (NovelReadMode) -> Unit,
    onFontSize: (Float) -> Unit,
    onLineHeight: (Float) -> Unit,
    onMargin: (Int) -> Unit,
    onTheme: (NovelTheme) -> Unit,
    onOrientation: (ScreenOrientation) -> Unit,
    onDismiss: () -> Unit
) {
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
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            SheetHeader(
                title = strings.novelDisplay,
                onClose = onDismiss,
                closeDescription = strings.close
            )

            SectionLabel(strings.novelReadMode)
            PillChoiceGrid(
                options = NovelReadMode.entries,
                selected = settings.readMode,
                onSelect = onReadMode,
                columns = 2,
                label = { modeLabel(it, strings) }
            )

            SectionLabel(strings.novelBackground)
            PillChoiceGrid(
                options = NovelTheme.entries,
                selected = settings.theme,
                onSelect = onTheme,
                columns = 3,
                label = { themeLabel(it, strings) }
            )

            NovelSliderRow(
                title = strings.novelFontSize,
                valueText = strings.novelFontSizeValue.format(settings.fontSizeSp.toInt())
            ) {
                Slider(
                    value = settings.fontSizeSp,
                    onValueChange = { onFontSize(it.roundToInt().toFloat()) },
                    valueRange = NovelReaderSettings.MIN_FONT_SIZE..NovelReaderSettings.MAX_FONT_SIZE,
                    steps = NovelReaderSettings.FONT_STEPS,
                    colors = sliderColors()
                )
            }

            NovelSliderRow(
                title = strings.novelLineHeight,
                valueText = strings.novelLineHeightValue.format(roundToTenth(settings.lineHeight))
            ) {
                Slider(
                    value = settings.lineHeight,
                    onValueChange = { onLineHeight(roundToTenth(it)) },
                    valueRange = NovelReaderSettings.MIN_LINE_HEIGHT..NovelReaderSettings.MAX_LINE_HEIGHT,
                    steps = NovelReaderSettings.LINE_STEPS,
                    colors = sliderColors()
                )
            }

            NovelSliderRow(
                title = strings.novelMargin,
                valueText = strings.novelMarginValue.format(settings.marginDp)
            ) {
                Slider(
                    value = settings.marginDp.toFloat(),
                    onValueChange = { onMargin(roundToMargin(it)) },
                    valueRange = NovelReaderSettings.MIN_MARGIN.toFloat()..NovelReaderSettings.MAX_MARGIN.toFloat(),
                    steps = NovelReaderSettings.MARGIN_STEPS,
                    colors = sliderColors()
                )
            }

            Spacer(Modifier.height(2.dp))
            NovelPreview(settings = settings, strings = strings)

            // 화면 방향: 기기 화면을 붙잡아 두는 설정(본문을 돌리는 것과 다르다). 만화 뷰어와 같은 값을 쓴다.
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

            Text(
                text = strings.settingsHint,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, start = 4.dp)
            )
        }
    }
}

/** 슬라이더 한 줄: 제목·현재 값 + 슬라이더. */
@Composable
private fun NovelSliderRow(
    title: String,
    valueText: String,
    slider: @Composable () -> Unit
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
        slider()
    }
}

/** 지금 설정 그대로 보이는 미리보기. 배경색까지 함께 보여 준다. */
@Composable
private fun NovelPreview(settings: NovelReaderSettings, strings: UiStrings) {
    val palette = settings.theme.palette()
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = palette.background,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.6f))
    ) {
        Text(
            text = strings.novelSampleText,
            modifier = Modifier.padding(
                horizontal = (settings.marginDp / 2).dp,
                vertical = 16.dp
            ),
            fontSize = settings.fontSizeSp.sp,
            lineHeight = (settings.fontSizeSp * settings.lineHeight).sp,
            color = palette.content,
            textAlign = TextAlign.Start
        )
    }
}

@Composable
private fun sliderColors() = SliderDefaults.colors(
    thumbColor = Coral400,
    activeTrackColor = Coral400
)

private fun roundToTenth(value: Float): Float = (value * 10f).roundToInt() / 10f

private fun roundToMargin(value: Float): Int {
    val snapped = (value / 4f).roundToInt() * 4
    return snapped.coerceIn(NovelReaderSettings.MIN_MARGIN, NovelReaderSettings.MAX_MARGIN)
}

/** 배경 테마의 이름. */
fun themeLabel(theme: NovelTheme, strings: UiStrings): String = when (theme) {
    NovelTheme.LIGHT -> strings.novelThemeLight
    NovelTheme.SEPIA -> strings.novelThemeSepia
    NovelTheme.DARK -> strings.novelThemeDark
}

/** 읽기 방식의 이름. */
fun modeLabel(mode: NovelReadMode, strings: UiStrings): String = when (mode) {
    NovelReadMode.SCROLL -> strings.novelReadModeScroll
    NovelReadMode.PAGE -> strings.novelReadModePage
}
