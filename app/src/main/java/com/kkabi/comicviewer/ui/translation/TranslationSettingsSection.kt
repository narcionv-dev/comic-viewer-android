package com.kkabi.comicviewer.ui.translation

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kkabi.comicviewer.core.translation.TranslationEngineType
import com.kkabi.comicviewer.core.translation.TranslationMode
import com.kkabi.comicviewer.core.translation.TranslationModelStatus
import com.kkabi.comicviewer.core.translation.TranslationSettings
import com.kkabi.comicviewer.ui.components.PillChoiceGrid
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.components.ToggleRow
import kotlin.math.roundToInt

/**
 * 뷰어 보기 설정 시트 안의 일본어 번역 구역.
 *
 * - 대사 번역 ON/OFF, 말풍선/효과음 토글, 표시 방식(원문/Overlay/번역 이미지)
 * - 글자 크기·굵기, 번역 배경 ON/OFF, 배경 투명도, 여백
 * - 온디바이스/클라우드 전환 — 클라우드를 고르면 외부 전송 고지 대화상자를 먼저 보여 주고 동의해야 바뀐다
 * - 모델 관리: OCR(내장)·번역 모델 설치 상태·버전·다운로드·삭제
 */
@Composable
fun TranslationSettingsSection(
    settings: TranslationSettings,
    modelStatus: TranslationModelStatus?,
    modelBusy: Boolean,
    onSettingsChange: (TranslationSettings) -> Unit,
    onDownloadModel: () -> Unit,
    onDeleteModel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val normalized = remember(settings) { settings.normalized() }
    var cloudDialogOpen by remember { mutableStateOf(false) }
    var deleteDialogOpen by remember { mutableStateOf(false) }

    Column(modifier = modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionLabel(TranslationUiStrings.sectionTitle)
        ToggleRow(
            title = TranslationUiStrings.masterToggle,
            hint = TranslationUiStrings.masterHint,
            checked = normalized.enabled,
            onCheckedChange = { onSettingsChange(normalized.copy(enabled = it)) }
        )

        if (normalized.enabled) {
            ToggleRow(
                title = TranslationUiStrings.dialogueToggle,
                hint = TranslationUiStrings.dialogueHint,
                checked = normalized.translateDialogue,
                onCheckedChange = { onSettingsChange(normalized.copy(translateDialogue = it)) }
            )
            ToggleRow(
                title = TranslationUiStrings.sfxToggle,
                hint = TranslationUiStrings.sfxHint,
                checked = normalized.translateSfx,
                onCheckedChange = { onSettingsChange(normalized.copy(translateSfx = it)) }
            )

            SectionLabel(TranslationUiStrings.modeTitle)
            PillChoiceGrid(
                options = TranslationMode.entries,
                selected = normalized.mode,
                onSelect = { onSettingsChange(normalized.copy(mode = it)) },
                columns = 3,
                label = { mode -> TranslationUiStrings.modeLabel(mode) }
            )
            Text(
                text = TranslationUiStrings.modeHint(normalized.mode),
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )

            SectionLabel(TranslationUiStrings.fontTitle)
            Text(
                text = "${TranslationUiStrings.fontSize} ${TranslationUiModels.fontSizeLabel(normalized.fontSizeSp)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 4.dp)
            )
            Slider(
                value = normalized.fontSizeSp,
                onValueChange = { value -> onSettingsChange(normalized.copy(fontSizeSp = value)) },
                valueRange = TranslationSettings.MIN_FONT_SIZE_SP..TranslationSettings.MAX_FONT_SIZE_SP,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = TranslationUiStrings.fontSize
                        stateDescription = TranslationUiModels.fontSizeLabel(normalized.fontSizeSp)
                    },
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = colors.outlineVariant.copy(alpha = 0.5f)
                )
            )
            Text(
                text = TranslationUiStrings.fontWeight,
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            PillChoiceGrid(
                options = TranslationSettings.FONT_WEIGHTS,
                selected = normalized.fontWeight,
                onSelect = { weight -> onSettingsChange(normalized.copy(fontWeight = weight)) },
                columns = 3,
                label = { weight -> TranslationUiModels.weightLabel(weight) }
            )

            ToggleRow(
                title = TranslationUiStrings.backgroundToggle,
                hint = TranslationUiStrings.backgroundHint,
                checked = normalized.backgroundEnabled,
                onCheckedChange = { onSettingsChange(normalized.copy(backgroundEnabled = it)) }
            )
            if (normalized.backgroundEnabled) {
                Text(
                    text = "${TranslationUiStrings.backgroundOpacity} ${TranslationUiModels.opacityLabel(normalized.backgroundOpacity)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.padding(start = 4.dp)
                )
                Slider(
                    value = normalized.backgroundOpacity,
                    onValueChange = { value -> onSettingsChange(normalized.copy(backgroundOpacity = value)) },
                    valueRange = 0f..1f,
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics {
                            contentDescription = TranslationUiStrings.backgroundOpacity
                            stateDescription = TranslationUiModels.opacityLabel(normalized.backgroundOpacity)
                        },
                    colors = SliderDefaults.colors(
                        thumbColor = colors.primary,
                        activeTrackColor = colors.primary,
                        inactiveTrackColor = colors.outlineVariant.copy(alpha = 0.5f)
                    )
                )
            }
            Text(
                text = "${TranslationUiStrings.paddingLabel} ${TranslationUiModels.paddingLabel(normalized.paddingDp)}",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface,
                modifier = Modifier.padding(start = 4.dp)
            )
            Slider(
                value = normalized.paddingDp,
                onValueChange = { value -> onSettingsChange(normalized.copy(paddingDp = value.roundToInt().toFloat())) },
                valueRange = 0f..TranslationSettings.MAX_PADDING_DP,
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics {
                        contentDescription = TranslationUiStrings.paddingLabel
                        stateDescription = TranslationUiModels.paddingLabel(normalized.paddingDp)
                    },
                colors = SliderDefaults.colors(
                    thumbColor = colors.primary,
                    activeTrackColor = colors.primary,
                    inactiveTrackColor = colors.outlineVariant.copy(alpha = 0.5f)
                )
            )

            SectionLabel(TranslationUiStrings.engineTitle)
            PillChoiceGrid(
                options = TranslationEngineType.entries,
                selected = normalized.engine,
                onSelect = { engine ->
                    if (engine == TranslationEngineType.CLOUD && !normalized.cloudConsentAccepted) {
                        cloudDialogOpen = true
                    } else {
                        onSettingsChange(
                            normalized.copy(
                                engine = engine,
                                cloudConsentAccepted = engine == TranslationEngineType.CLOUD && normalized.cloudConsentAccepted
                            )
                        )
                    }
                },
                columns = 2,
                label = { engine -> TranslationUiStrings.engineLabel(engine) }
            )
            Text(
                text = if (normalized.engine == TranslationEngineType.CLOUD) {
                    TranslationUiStrings.engineCloudHint
                } else {
                    TranslationUiStrings.engineOnDeviceHint
                },
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(start = 4.dp, top = 2.dp)
            )
            if (normalized.engine == TranslationEngineType.CLOUD) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.errorContainer.copy(alpha = 0.6f),
                    contentColor = colors.onErrorContainer
                ) {
                    Text(
                        text = TranslationSettings.EXTERNAL_TRANSFER_NOTICE,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
            }
        }

        // ---- 모델 관리 ----
        SectionLabel(TranslationUiStrings.modelTitle)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .padding(horizontal = 4.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            ModelRow(
                label = TranslationUiStrings.modelOcrLabel,
                value = buildString {
                    append(if (modelStatus?.ocrBundled != false) TranslationUiStrings.modelOcrBundled else TranslationUiStrings.modelMissing)
                    modelStatus?.ocrVersion?.let { append(" · ").append(TranslationUiStrings.modelVersionFormat.format(it)) }
                }
            )
            ModelRow(
                label = TranslationUiStrings.modelTranslationLabel,
                value = TranslationUiModels.modelSummary(modelStatus) +
                    (modelStatus?.translationVersion?.let { " · " + TranslationUiStrings.modelVersionFormat.format(it) } ?: "")
            )
            if (modelStatus?.availabilityReason != null && !modelBusy) {
                Text(
                    text = modelStatus.availabilityReason,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(2.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TranslationActionButton(
                    label = if (modelBusy) TranslationUiStrings.modelDownloading else TranslationUiStrings.modelDownload,
                    enabled = !modelBusy,
                    emphasized = modelStatus?.translationInstalled != true,
                    onClick = onDownloadModel,
                    modifier = Modifier.weight(1f)
                )
                TranslationActionButton(
                    label = TranslationUiStrings.modelDelete,
                    enabled = !modelBusy && modelStatus?.translationInstalled == true,
                    emphasized = false,
                    onClick = { deleteDialogOpen = true },
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }

    if (cloudDialogOpen) {
        AlertDialog(
            onDismissRequest = { cloudDialogOpen = false },
            title = { Text(TranslationUiStrings.cloudDialogTitle) },
            text = { Text(TranslationSettings.EXTERNAL_TRANSFER_NOTICE) },
            confirmButton = {
                TextButton(
                    onClick = {
                        cloudDialogOpen = false
                        onSettingsChange(
                            normalized.copy(engine = TranslationEngineType.CLOUD, cloudConsentAccepted = true)
                        )
                    }
                ) {
                    Text(TranslationUiStrings.cloudDialogConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { cloudDialogOpen = false }) {
                    Text(TranslationUiStrings.cloudDialogCancel)
                }
            }
        )
    }

    if (deleteDialogOpen) {
        AlertDialog(
            onDismissRequest = { deleteDialogOpen = false },
            title = { Text(TranslationUiStrings.modelDeleteConfirmTitle) },
            text = { Text(TranslationUiStrings.modelDeleteConfirmBody) },
            confirmButton = {
                TextButton(
                    onClick = {
                        deleteDialogOpen = false
                        onDeleteModel()
                    }
                ) {
                    Text(TranslationUiStrings.modelDeleteConfirm)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteDialogOpen = false }) {
                    Text(TranslationUiStrings.cloudDialogCancel)
                }
            }
        )
    }
}

@Composable
private fun ModelRow(label: String, value: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.titleSmall,
            color = colors.onSurface,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant
        )
    }
}

@Composable
private fun TranslationActionButton(
    label: String,
    enabled: Boolean,
    emphasized: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    val container = when {
        !enabled -> colors.surfaceVariant.copy(alpha = 0.35f)
        emphasized -> colors.primary
        else -> colors.surfaceVariant.copy(alpha = 0.55f)
    }
    val content = when {
        !enabled -> colors.onSurfaceVariant.copy(alpha = 0.5f)
        emphasized -> colors.onPrimary
        else -> colors.onSurfaceVariant
    }
    Surface(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(50))
            .clickable(enabled = enabled, onClick = onClick),
        shape = RoundedCornerShape(50),
        color = container,
        contentColor = content,
        border = if (enabled && !emphasized) BorderStroke(1.dp, colors.outlineVariant) else null
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1
            )
        }
    }
}
