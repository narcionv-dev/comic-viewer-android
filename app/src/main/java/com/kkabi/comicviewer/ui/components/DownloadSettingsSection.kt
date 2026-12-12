package com.kkabi.comicviewer.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.download.DownloadConfig
import com.kkabi.comicviewer.ui.data.DownloadSettingsModel
import com.kkabi.comicviewer.ui.i18n.LocalStrings
import kotlin.math.roundToInt

/**
 * 설정 시트의 **저장 속도** 구역.
 *
 * 코어의 동시성·속도 설정 세 가지를 슬라이더와 선택 칩으로 보여 준다.
 * - 한 번에 받을 이미지(전역 동시성) **1~8장**, 기본 8
 * - 사이트 하나에서 한 번에(호스트 동시성) **1~4장**, 기본 4
 * - 사이트별 초당 요청 **제한 없음 / 2 / 4 / 10회**, 기본 제한 없음
 *
 * 값은 코어([DownloadConfig])가 범위를 잘라 내고, 화면은 [DownloadSettingsModel]의 규칙만 따른다.
 * 슬라이더는 **손을 뗄 때** 한 번 저장한다(끄는 동안 SharedPreferences를 계속 쓰지 않게).
 * 바뀐 값은 다음 저장(다음 요청)부터 적용되고, 이미 받고 있는 화는 그대로 끝난다.
 */
@Composable
fun DownloadSettingsSection(
    config: DownloadConfig,
    onGlobalConcurrencyChange: (Int) -> Unit,
    onHostConcurrencyChange: (Int) -> Unit,
    onHostRequestsPerSecondChange: (Double) -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalStrings.current
    val colors = MaterialTheme.colorScheme

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SectionLabel(strings.downloadSpeed)
        Text(
            text = DownloadSettingsModel.summary(config, strings),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )

        ConcurrencySlider(
            title = strings.globalConcurrency,
            hint = strings.globalConcurrencyHint,
            value = config.globalConcurrency,
            range = DownloadSettingsModel.GLOBAL_RANGE,
            valueText = { count -> strings.concurrencyValue.format(count) },
            onCommit = onGlobalConcurrencyChange
        )
        ConcurrencySlider(
            title = strings.hostConcurrency,
            hint = strings.hostConcurrencyHint,
            value = config.hostConcurrency,
            range = DownloadSettingsModel.HOST_RANGE,
            valueText = { count -> strings.concurrencyValue.format(count) },
            onCommit = onHostConcurrencyChange
        )

        Text(
            text = strings.hostRequestRate,
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
            modifier = Modifier.padding(start = 4.dp, top = 2.dp)
        )
        Text(
            text = strings.hostRequestRateHint,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        PillChoiceGrid(
            options = DownloadSettingsModel.RATE_CHOICES,
            selected = DownloadSettingsModel.rateChoice(config.hostRequestsPerSecond),
            onSelect = onHostRequestsPerSecondChange,
            columns = 2,
            label = { rate -> DownloadSettingsModel.rateLabel(rate, strings) }
        )

        Text(
            text = strings.downloadSpeedNote,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp, start = 4.dp)
        )
    }
}

/**
 * 정수 하나를 고르는 슬라이더 한 줄. 제목·설명과 지금 값을 함께 보여 준다.
 *
 * 끄는 동안은 화면 안 값만 따라가고, 손을 뗄 때([Slider]의 `onValueChangeFinished`) [onCommit]으로
 * 정수 하나를 넘긴다. 화면 밖 설정이 바뀌면(=[value]) 슬라이더도 그 값으로 다시 맞춘다.
 */
@Composable
private fun ConcurrencySlider(
    title: String,
    hint: String,
    value: Int,
    range: IntRange,
    valueText: (Int) -> String,
    onCommit: (Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val safeValue = value.coerceIn(range)
    var slider by remember(safeValue) { mutableFloatStateOf(safeValue.toFloat()) }
    val rounded = slider.roundToInt().coerceIn(range)

    Column(modifier = Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 4.dp),
                style = MaterialTheme.typography.titleSmall,
                color = colors.onSurface
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = valueText(rounded),
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = colors.primary
            )
        }
        Text(
            text = hint,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            modifier = Modifier.padding(start = 4.dp)
        )
        Slider(
            value = slider,
            onValueChange = { slider = it },
            onValueChangeFinished = {
                val next = slider.roundToInt().coerceIn(range)
                if (next != safeValue) onCommit(next)
            },
            valueRange = DownloadSettingsModel.sliderRange(range),
            steps = DownloadSettingsModel.sliderSteps(range),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        )
    }
}
