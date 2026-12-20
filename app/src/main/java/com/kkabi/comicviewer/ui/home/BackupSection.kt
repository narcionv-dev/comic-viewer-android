package com.kkabi.comicviewer.ui.home

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.kkabi.comicviewer.core.backup.AndroidBackup
import com.kkabi.comicviewer.core.backup.BackupError
import com.kkabi.comicviewer.core.backup.BackupErrorCode
import com.kkabi.comicviewer.core.backup.BackupExportResult
import com.kkabi.comicviewer.core.backup.BackupInspection
import com.kkabi.comicviewer.core.backup.BackupRestoreResult
import com.kkabi.comicviewer.core.backup.RestoreMode
import com.kkabi.comicviewer.ui.components.SectionLabel
import com.kkabi.comicviewer.ui.i18n.BackupUiStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 지금 진행 중인 백업 작업(없으면 null). 그동안 두 버튼을 잠근다. */
private enum class BackupBusy(val message: String) {
    EXPORT(BackupUiStrings.exporting),
    INSPECT(BackupUiStrings.inspecting),
    RESTORE(BackupUiStrings.restoring)
}

/**
 * P0-1 홈 설정 시트의 「전체 데이터 백업 및 복원」 구역 — Material 3 Compose UI.
 *
 * - **백업(내보내기)**: SAF `CreateDocument("application/zip")` — `clickviewer-backup-YYYYMMDD-HHmm.zip`.
 *   `contentResolver.openOutputStream(uri).use { AndroidBackup.engine(app).exportTo(it) }`
 * - **복원(가져오기)**: SAF `OpenDocument()`(`application/zip`·`application/octet-stream`·모든 형식).
 *   `openInputStream(uri).use { engine.inspect(it) }` → 미리보기 다이얼로그(항목 수·주의·현재 데이터)
 *   → 「병합 복원 (MERGE)」 또는 「덮어쓰기 복원 (OVERWRITE)」(2차 확인) → `engine.restore(document, mode)`.
 * - **비동기**: `rememberCoroutineScope()` + `Dispatchers.IO`. 전역 스코프·새 스레드·Activity 참조 없음.
 *   엔진에는 `applicationContext`만 넘기고, 스트림은 모두 `use { }`로 닫는다.
 *
 * 같은 시트의 「API·링크 수정」에 있는 '주소 설정 백업'(텍스트 4줄)과 다르다. 이 백업은
 * 즐겨찾기·보관함·읽던 위치·최근 기록·화면 설정·주소 설정을 ZIP 파일 하나에 담는다.
 * Firecrawl API 키·로그인 토큰·쿠키·다운로드 파일은 들어가지 않는다(코어 허용 목록).
 *
 * [onRestored]는 복원 성공 뒤 호출된다. 홈 설정 시트가 최근 기록·주소 구역을 다시 읽는 데 쓴다.
 */
@Composable
fun BackupSection(onRestored: () -> Unit = {}) {
    // Activity가 아니라 applicationContext만 들고 있는다(RAM 누수 방지).
    val appContext = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val s = BackupUiStrings
    val colors = MaterialTheme.colorScheme

    var busy by remember { mutableStateOf<BackupBusy?>(null) }
    var pendingName by remember { mutableStateOf(BackupUi.backupFileName(System.currentTimeMillis())) }
    var preview by remember { mutableStateOf<BackupInspection.Valid?>(null) }
    var confirmOverwrite by remember { mutableStateOf(false) }
    var notice by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<String?>(null) }

    // ---- SAF: 백업 저장(CreateDocument) ----
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupUi.MIME_ZIP)
    ) { uri ->
        if (uri != null) {
            busy = BackupBusy.EXPORT
            notice = null
            feedback = null
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    try {
                        val engine = AndroidBackup.engine(appContext)
                        val out = appContext.contentResolver.openOutputStream(uri)
                            ?: return@withContext BackupExportResult.Failure(
                                BackupError(BackupErrorCode.IO_ERROR, BackupUiStrings.exportOpenFailed)
                            )
                        out.use { stream -> engine.exportTo(stream) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        BackupExportResult.Failure(
                            BackupError(BackupErrorCode.IO_ERROR, BackupUiStrings.exportWriteFailed, t.message)
                        )
                    }
                }
                busy = null
                when (result) {
                    is BackupExportResult.Success -> {
                        feedback = BackupUi.exportResultMessage(result)
                        Toast.makeText(appContext, BackupUiStrings.exportDoneTitle, Toast.LENGTH_SHORT).show()
                    }

                    is BackupExportResult.Failure -> {
                        notice = BackupUi.errorText(result.error)
                    }
                }
            }
        }
    }

    // ---- SAF: 백업 파일 열기(OpenDocument) → inspect ----
    val openLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            busy = BackupBusy.INSPECT
            notice = null
            feedback = null
            scope.launch {
                val inspection = withContext(Dispatchers.IO) {
                    try {
                        val engine = AndroidBackup.engine(appContext)
                        val input = appContext.contentResolver.openInputStream(uri)
                            ?: return@withContext BackupInspection.Invalid(
                                BackupError(BackupErrorCode.IO_ERROR, BackupUiStrings.restoreOpenFailed)
                            )
                        input.use { stream -> engine.inspect(stream) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (t: Throwable) {
                        BackupInspection.Invalid(
                            BackupError(BackupErrorCode.IO_ERROR, BackupUiStrings.restoreReadFailed, t.message)
                        )
                    }
                }
                busy = null
                when (inspection) {
                    is BackupInspection.Valid -> {
                        confirmOverwrite = false
                        preview = inspection
                    }

                    is BackupInspection.Invalid -> {
                        notice = BackupUi.errorText(inspection.error)
                    }
                }
            }
        }
    }

    // ---- 검증된 문서를 고른 방식으로 반영 ----
    val startRestore: (BackupInspection.Valid, RestoreMode) -> Unit = { valid, mode ->
        preview = null
        confirmOverwrite = false
        busy = BackupBusy.RESTORE
        notice = null
        feedback = null
        scope.launch {
            val result = withContext(Dispatchers.IO) {
                try {
                    AndroidBackup.engine(appContext).restore(valid.document, mode)
                } catch (e: CancellationException) {
                    throw e
                } catch (t: Throwable) {
                    BackupRestoreResult.Failure(
                        BackupError(BackupErrorCode.RESTORE_FAILED, BackupUiStrings.restoreFailed, t.message)
                    )
                }
            }
            busy = null
            val message = BackupUi.restoreResultMessage(result)
            feedback = message
            when (result) {
                is BackupRestoreResult.Success -> {
                    // 설정·즐겨찾기·보관함은 DataStore 흐름이 자동 반영되고, 최근 기록은 다시 읽게 알린다.
                    onRestored()
                    Toast.makeText(appContext, message, Toast.LENGTH_LONG).show()
                }

                is BackupRestoreResult.Failure -> {
                    notice = BackupUi.errorText(result.error)
                }
            }
        }
    }

    SectionLabel(s.sectionTitle)

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            color = colors.surfaceVariant.copy(alpha = 0.4f)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = s.sectionHint,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurface
                )
                Spacer(Modifier.size(4.dp))
                Text(
                    text = s.includedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                Text(
                    text = s.includedItems,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Text(
                    text = s.excludedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.primary
                )
                Text(
                    text = s.excludedItems,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(Modifier.size(2.dp))
                Text(
                    text = s.addressBackupNote,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        BackupActionRow(
            label = s.exportButton,
            enabled = busy == null,
            onClick = {
                pendingName = BackupUi.backupFileName(System.currentTimeMillis())
                exportLauncher.launch(pendingName)
            }
        )
        BackupActionRow(
            label = s.restoreButton,
            enabled = busy == null,
            onClick = { openLauncher.launch(BackupUi.OPEN_MIME_TYPES) }
        )

        busy?.let { task ->
            Row(
                modifier = Modifier.padding(start = 4.dp, top = 2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = colors.primary
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = task.message,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant
                )
            }
        }

        feedback?.let { message ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = colors.primary.copy(alpha = 0.12f)
            ) {
                Text(
                    text = message,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    style = MaterialTheme.typography.labelMedium,
                    color = colors.onSurface
                )
            }
        }
    }

    // ---- 미리보기 → 복원 방식 선택 → (덮어쓰기) 2차 확인 ----
    preview?.let { valid ->
        val ui = remember(valid.preview) { BackupUi.previewUi(valid.preview) }
        if (confirmOverwrite) {
            OverwriteConfirmDialog(
                enabled = busy == null,
                onConfirm = { startRestore(valid, RestoreMode.OVERWRITE) },
                onBack = { confirmOverwrite = false }
            )
        } else {
            BackupPreviewDialog(
                ui = ui,
                enabled = busy == null,
                onMerge = { startRestore(valid, RestoreMode.MERGE) },
                onOverwrite = { confirmOverwrite = true },
                onDismiss = { preview = null }
            )
        }
    }

    notice?.let { message ->
        AlertDialog(
            onDismissRequest = { notice = null },
            title = { Text(s.noticeTitle) },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Text(
                        text = message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurface
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = { notice = null }) { Text(s.confirm) }
            }
        )
    }
}

/** 백업·복원 동작 버튼 한 줄. 진행 중이면 흐리게 보이고 눌리지 않는다. */
@Composable
private fun BackupActionRow(
    label: String,
    enabled: Boolean,
    onClick: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 46.dp)
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        color = colors.surfaceVariant.copy(alpha = if (enabled) 0.45f else 0.25f)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = if (enabled) colors.onSurface else colors.onSurfaceVariant.copy(alpha = 0.6f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/** 백업 미리보기·복원 방식 선택 대화상자. */
@Composable
private fun BackupPreviewDialog(
    ui: BackupUi.BackupPreviewUi,
    enabled: Boolean,
    onMerge: () -> Unit,
    onOverwrite: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val s = BackupUiStrings
    Dialog(onDismissRequest = { if (enabled) onDismiss() }) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = colors.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = s.previewTitle,
                    style = MaterialTheme.typography.titleLarge,
                    color = colors.onSurface
                )
                Text(
                    text = s.previewSubtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = "${s.previewCreatedAt} ${ui.createdAtText} · ${s.previewSchema.format(ui.schemaVersion)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = colors.surfaceVariant.copy(alpha = 0.45f)
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ui.rows.forEach { row ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = row.label,
                                        modifier = Modifier.weight(1f),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.onSurface
                                    )
                                    Text(
                                        text = s.countUnit.format(row.backupCount),
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.primary
                                    )
                                }
                            }
                        }
                    }
                    if (ui.hasCurrentData) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.error.copy(alpha = 0.10f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = s.hasCurrentDataTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.error
                                )
                                Text(
                                    text = s.hasCurrentDataBody,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                                Text(
                                    text = s.currentSummaryPrefix + ui.currentSummary,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                    if (ui.warnings.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = colors.surfaceVariant.copy(alpha = 0.45f)
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = s.warningsTitle,
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = colors.onSurface
                                )
                                ui.warnings.forEach { warning ->
                                    Text(
                                        text = "• $warning",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = s.overwriteCaution,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant
                    )
                }

                BackupDialogButton(
                    title = BackupUi.restoreModeLabel(RestoreMode.MERGE),
                    hint = BackupUi.restoreModeHint(RestoreMode.MERGE),
                    enabled = enabled,
                    primary = true,
                    onClick = onMerge
                )
                BackupDialogButton(
                    title = BackupUi.restoreModeLabel(RestoreMode.OVERWRITE),
                    hint = BackupUi.restoreModeHint(RestoreMode.OVERWRITE),
                    enabled = enabled,
                    primary = false,
                    danger = true,
                    onClick = onOverwrite
                )
                TextButton(
                    onClick = { if (enabled) onDismiss() },
                    modifier = Modifier.align(Alignment.End)
                ) {
                    Text(s.cancel)
                }
            }
        }
    }
}

/** 미리보기 대화상자의 복원 방식 버튼(제목 + 한 줄 설명). */
@Composable
private fun BackupDialogButton(
    title: String,
    hint: String,
    enabled: Boolean,
    primary: Boolean,
    onClick: () -> Unit,
    danger: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(14.dp)
    val background = when {
        primary -> if (enabled) colors.primary else colors.primary.copy(alpha = 0.4f)
        danger -> colors.error.copy(alpha = if (enabled) 0.12f else 0.06f)
        else -> colors.surfaceVariant.copy(alpha = 0.5f)
    }
    val foreground = when {
        primary -> colors.onPrimary
        danger -> colors.error
        else -> colors.onSurface
    }
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .clickable(enabled = enabled, onClick = onClick),
        shape = shape,
        color = background,
        contentColor = foreground
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.size(2.dp))
            Text(
                text = hint,
                style = MaterialTheme.typography.labelSmall,
                color = foreground.copy(alpha = 0.82f)
            )
        }
    }
}

/** 덮어쓰기 복원 2차 확인 대화상자. */
@Composable
private fun OverwriteConfirmDialog(
    enabled: Boolean,
    onConfirm: () -> Unit,
    onBack: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val s = BackupUiStrings
    AlertDialog(
        onDismissRequest = { if (enabled) onBack() },
        title = { Text(s.overwriteConfirmTitle) },
        text = {
            Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    text = s.overwriteConfirmBody,
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurface
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onConfirm, enabled = enabled) {
                Text(
                    text = s.overwriteConfirmAction,
                    color = if (enabled) colors.error else colors.error.copy(alpha = 0.5f),
                    fontWeight = FontWeight.SemiBold
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onBack, enabled = enabled) { Text(s.back) }
        }
    )
}
