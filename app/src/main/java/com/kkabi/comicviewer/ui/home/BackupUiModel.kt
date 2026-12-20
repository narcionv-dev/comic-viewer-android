package com.kkabi.comicviewer.ui.home

import com.kkabi.comicviewer.core.backup.BackupCounts
import com.kkabi.comicviewer.core.backup.BackupError
import com.kkabi.comicviewer.core.backup.BackupErrorCode
import com.kkabi.comicviewer.core.backup.BackupExportResult
import com.kkabi.comicviewer.core.backup.BackupPreview
import com.kkabi.comicviewer.core.backup.BackupRestoreResult
import com.kkabi.comicviewer.core.backup.RestoreMode
import com.kkabi.comicviewer.ui.i18n.BackupUiStrings
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * P0-1 「전체 데이터 백업 및 복원」 화면의 순수 모델·포맷터.
 *
 * Android·Compose를 쓰지 않아 JVM 단위 테스트로 그대로 검증한다.
 * - SAF 파일 이름(`clickviewer-backup-YYYYMMDD-HHmm.zip`)
 * - 미리보기 항목 행·경고·현재 데이터 요약
 * - 복원 방식 라벨·덮어쓰기 확인·결과 문장·오류 문장
 */
object BackupUi {

    /** `CreateDocument`에 넘기는 MIME 형식. */
    const val MIME_ZIP = "application/zip"

    /** `OpenDocument`에 넘기는 형식 목록(일부 파일 관리자는 octet-stream·모든 형식으로만 고르게 한다). */
    val OPEN_MIME_TYPES: Array<String> = arrayOf(
        "application/zip",
        "application/octet-stream",
        "*/*"
    )

    /** 백업 파일 이름 접두어. */
    const val FILE_PREFIX = "clickviewer-backup-"

    private val FILE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyyMMdd-HHmm", Locale.US)

    private val DATE_FORMAT: DateTimeFormatter =
        DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)

    /** SAF에 제안하는 백업 파일 이름 `clickviewer-backup-YYYYMMDD-HHmm.zip`. */
    fun backupFileName(nowMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        val stamp = Instant.ofEpochMilli(nowMillis).atZone(zone).format(FILE_FORMAT)
        return "${FILE_PREFIX}${stamp}.zip"
    }

    /** 미리보기 대화상자에 보여 줄 항목 한 줄(백업 개수 + 지금 기기 개수). */
    data class BackupCountRow(
        val label: String,
        val backupCount: Int,
        val currentCount: Int
    )

    /** 미리보기 대화상자용 화면 모델. */
    data class BackupPreviewUi(
        val createdAtText: String,
        val schemaVersion: Int,
        val rows: List<BackupCountRow>,
        val backupTotal: Int,
        val currentTotal: Int,
        val currentSummary: String,
        val hasCurrentData: Boolean,
        val warnings: List<String>
    )

    /** [BackupPreview]를 화면 문구·행으로 정리한다. */
    fun previewUi(preview: BackupPreview, zone: ZoneId = ZoneId.systemDefault()): BackupPreviewUi {
        val rows = listOf(
            BackupCountRow(BackupUiStrings.rowFavorites, preview.favoriteCount, preview.currentCounts.favorites),
            BackupCountRow(BackupUiStrings.rowLibrary, preview.libraryCount, preview.currentCounts.library),
            BackupCountRow(BackupUiStrings.rowReadingPositions, preview.readingPositionCount, preview.currentCounts.readingPositions),
            BackupCountRow(BackupUiStrings.rowRecentChapters, preview.recentChapterCount, preview.currentCounts.recentChapters),
            BackupCountRow(BackupUiStrings.rowUiSettings, preview.uiSettingCount, preview.currentCounts.uiSettings),
            BackupCountRow(BackupUiStrings.rowApiUrls, preview.apiUrlCount, preview.currentCounts.apiUrls)
        )
        return BackupPreviewUi(
            createdAtText = formatCreatedAt(preview.createdAt, zone),
            schemaVersion = preview.schemaVersion,
            rows = rows,
            backupTotal = preview.counts.total,
            currentTotal = preview.currentCounts.total,
            currentSummary = rows.joinToString(" · ") { "${it.label} ${it.currentCount}" },
            hasCurrentData = preview.hasCurrentData,
            warnings = preview.warnings
        )
    }

    /** 만든 시각(epoch millis)을 `yyyy-MM-dd HH:mm`으로 보여 준다. 0 이하면 '알 수 없음'. */
    fun formatCreatedAt(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String {
        if (millis <= 0L) return BackupUiStrings.previewUnknownDate
        return Instant.ofEpochMilli(millis).atZone(zone).format(DATE_FORMAT)
    }

    /** 복원 방식 버튼 이름. */
    fun restoreModeLabel(mode: RestoreMode): String = when (mode) {
        RestoreMode.MERGE -> BackupUiStrings.mergeTitle
        RestoreMode.OVERWRITE -> BackupUiStrings.overwriteTitle
    }

    /** 복원 방식 한 줄 설명. */
    fun restoreModeHint(mode: RestoreMode): String = when (mode) {
        RestoreMode.MERGE -> BackupUiStrings.mergeHint
        RestoreMode.OVERWRITE -> BackupUiStrings.overwriteHint
    }

    /** 엔진 메시지가 비었을 때만 쓰는 오류 코드별 문구. */
    fun errorFallback(code: BackupErrorCode): String = when (code) {
        BackupErrorCode.EMPTY_ARCHIVE -> BackupUiStrings.errorEmptyArchive
        BackupErrorCode.INVALID_ZIP -> BackupUiStrings.errorInvalidZip
        BackupErrorCode.LIMIT_EXCEEDED -> BackupUiStrings.errorLimitExceeded
        BackupErrorCode.MISSING_MANIFEST -> BackupUiStrings.errorMissingManifest
        BackupErrorCode.INVALID_MANIFEST -> BackupUiStrings.errorInvalidManifest
        BackupErrorCode.UNSUPPORTED_SCHEMA_VERSION -> BackupUiStrings.errorUnsupportedSchema
        BackupErrorCode.INVALID_SCHEMA_VERSION -> BackupUiStrings.errorInvalidSchema
        BackupErrorCode.MISSING_FILE -> BackupUiStrings.errorMissingFile
        BackupErrorCode.UNEXPECTED_FILE -> BackupUiStrings.errorUnexpectedFile
        BackupErrorCode.CHECKSUM_MISMATCH -> BackupUiStrings.errorChecksumMismatch
        BackupErrorCode.INVALID_JSON -> BackupUiStrings.errorInvalidJson
        BackupErrorCode.INVALID_CONTENT -> BackupUiStrings.errorInvalidContent
        BackupErrorCode.INVALID_URL -> BackupUiStrings.errorInvalidUrl
        BackupErrorCode.LIVE_READ_FAILED -> BackupUiStrings.errorLiveReadFailed
        BackupErrorCode.RESTORE_FAILED -> BackupUiStrings.errorRestoreFailed
        BackupErrorCode.IO_ERROR -> BackupUiStrings.errorIo
    }

    /** 사용자에게 보여 줄 오류 문장. 엔진의 한국어 메시지를 그대로 쓰고, 비었을 때만 기본 문구. */
    fun errorText(error: BackupError): String =
        error.message.trim().takeIf { it.isNotEmpty() } ?: errorFallback(error.code)

    /** 내보내기 결과를 한 문장으로. */
    fun exportResultMessage(result: BackupExportResult): String = when (result) {
        is BackupExportResult.Success -> BackupUiStrings.exportDone.format(result.counts.total)
        is BackupExportResult.Failure -> "${BackupUiStrings.exportFailed} ${errorText(result.error)}"
    }

    /** 복원 결과를 한 문장으로. */
    fun restoreResultMessage(result: BackupRestoreResult): String = when (result) {
        is BackupRestoreResult.Success -> {
            val template = if (result.mode == RestoreMode.OVERWRITE) {
                BackupUiStrings.restoreDoneOverwrite
            } else {
                BackupUiStrings.restoreDoneMerge
            }
            template.format(result.appliedCounts.total)
        }

        is BackupRestoreResult.Failure -> "${BackupUiStrings.restoreFailed} ${errorText(result.error)}"
    }

    /** 미리보기 요약 문장(테스트·접근성용). */
    fun backupCountsTotal(counts: BackupCounts): Int = counts.total
}
