package com.kkabi.comicviewer.core.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** 살아 있는 저장소 한 묶음(즐겨찾기·위치·설정·주소)을 읽고 통째로 바꾸는 통로. */
internal interface BackupSectionStore<T> {
    suspend fun read(): T

    /** [value]로 그 저장소의 허용 키만 원자적으로 바꾼다. 실패하면 예외를 던진다. */
    suspend fun write(value: T)
}

internal class BackupLiveStores(
    val favorites: BackupSectionStore<FavoritesSection>,
    val positions: BackupSectionStore<PositionsSection>,
    val uiSettings: BackupSectionStore<Map<String, StoredValue>>,
    val apiUrls: BackupSectionStore<Map<String, String>>
) {
    suspend fun readAll(): BackupSnapshot = BackupSnapshot(
        favorites = favorites.read(),
        positions = positions.read(),
        uiSettings = uiSettings.read(),
        apiUrls = apiUrls.read()
    )
}

/**
 * P0-1 전체 백업/복원 엔진(순수 코어).
 *
 * 앱에서는 [AndroidBackup.engine]으로 만든 인스턴스를 쓰고, 단위 테스트에서는 가짜 저장소를 넘긴다.
 * 흐름:
 * 1. [exportBytes]/[exportTo] — 지금 데이터를 ZIP 컨테이너로 내보낸다(허용 키만).
 * 2. [inspect] — **아무것도 바꾸지 않고** 압축·JSON·체크섬·schemaVersion을 검증하고
 *    [BackupPreview]를 돌려준다. ui는 이걸로 미리보기·병합/덮어쓰기 선택을 띄운다.
 * 3. [restore] — 검증된 [BackupDocument]를 [RestoreMode.MERGE] 또는 [RestoreMode.OVERWRITE]로 반영한다.
 *    반영 도중 실패하면 이미 쓴 저장소를 원래 값으로 되돌린다(기존 데이터 불변).
 */
class BackupEngine internal constructor(
    private val live: BackupLiveStores,
    private val clock: () -> Long = { System.currentTimeMillis() },
    private val appVersion: String? = null
) {

    /** 지금 기기 데이터를 백업 ZIP 바이트로 만든다. */
    suspend fun exportBytes(): BackupExportResult {
        val snapshot = try {
            live.readAll()
        } catch (t: Throwable) {
            return BackupExportResult.Failure(
                BackupError(BackupErrorCode.LIVE_READ_FAILED, "기기 데이터를 읽지 못해 백업하지 못했어요.", t.message)
            )
        }
        return try {
            val archive = BackupArchive.encode(snapshot, clock(), appVersion)
            BackupExportResult.Success(
                archive = archive,
                counts = snapshot.counts(),
                warnings = BackupWarnings.forSnapshot(snapshot)
            )
        } catch (t: Throwable) {
            BackupExportResult.Failure(
                BackupError(BackupErrorCode.IO_ERROR, "백업 파일을 만들지 못했어요.", t.message)
            )
        }
    }

    /** [output]에 백업 ZIP을 쓴다(SAF 출력 스트림에 바로 넘기면 된다). 스트림은 닫지 않는다. */
    suspend fun exportTo(output: OutputStream): BackupExportResult {
        val result = exportBytes()
        if (result is BackupExportResult.Success) {
            try {
                output.write(result.archive)
                output.flush()
            } catch (t: IOException) {
                return BackupExportResult.Failure(
                    BackupError(BackupErrorCode.IO_ERROR, "백업 파일을 저장하지 못했어요.", t.message)
                )
            }
        }
        return result
    }

    /** 백업 파일 바이트를 검증하고 미리보기를 돌려준다. 저장소는 전혀 바꾸지 않는다. */
    suspend fun inspect(bytes: ByteArray): BackupInspection =
        when (val decoded = BackupArchive.decode(bytes)) {
            is BackupArchive.Decode.Failure -> BackupInspection.Invalid(decoded.error)
            is BackupArchive.Decode.Success -> validInspection(decoded)
        }

    /** 입력 스트림에서 최대 크기만큼만 읽어 [inspect]한다(스트림은 닫지 않는다). */
    suspend fun inspect(input: InputStream): BackupInspection {
        val bytes = try {
            readArchiveBytes(input)
        } catch (t: IOException) {
            return BackupInspection.Invalid(
                BackupError(BackupErrorCode.IO_ERROR, "백업 파일을 읽지 못했어요.", t.message)
            )
        } ?: return BackupInspection.Invalid(
            BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 파일이 너무 커요.")
        )
        return inspect(bytes)
    }

    /** 파일 바이트를 그대로 검증해 복원한다(검사 실패 시 저장소 불변). */
    suspend fun restore(bytes: ByteArray, mode: RestoreMode): BackupRestoreResult =
        when (val inspection = inspect(bytes)) {
            is BackupInspection.Invalid -> BackupRestoreResult.Failure(inspection.error)
            is BackupInspection.Valid -> restore(inspection.document, mode)
        }

    /** 입력 스트림을 읽어 검증한 뒤 복원한다(스트림은 닫지 않는다). */
    suspend fun restore(input: InputStream, mode: RestoreMode): BackupRestoreResult {
        val bytes = try {
            readArchiveBytes(input)
        } catch (t: IOException) {
            return BackupRestoreResult.Failure(
                BackupError(BackupErrorCode.IO_ERROR, "백업 파일을 읽지 못했어요.", t.message)
            )
        } ?: return BackupRestoreResult.Failure(
            BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 파일이 너무 커요.")
        )
        return restore(bytes, mode)
    }

    /**
     * [inspect]로 검증한 문서를 [mode]에 따라 반영한다.
     *
     * 병합은 기존 항목을 남기고 같은 주소·키는 백업 값으로 바꾸며, 덮어쓰기는 허용 키를 백업 내용으로 교체한다.
     * 어느 저장소든 반영이 실패하면 이미 반영한 저장소(그리고 부분 반영됐을 수 있는 저장소)를 원래 값으로 되돌린다.
     */
    suspend fun restore(document: BackupDocument, mode: RestoreMode): BackupRestoreResult {
        val backup = document.snapshot
        val before = try {
            live.readAll()
        } catch (t: Throwable) {
            return BackupRestoreResult.Failure(
                BackupError(BackupErrorCode.LIVE_READ_FAILED, "기기 데이터를 읽지 못해 복원하지 못했어요.", t.message)
            )
        }
        val target = if (mode == RestoreMode.OVERWRITE) backup else BackupMerge.merge(before, backup)

        val applied = ArrayList<Section>()
        var failed: Section? = null
        try {
            for (section in Section.entries) {
                failed = section
                writeSection(section, target)
                applied.add(section)
                failed = null
            }
        } catch (t: Throwable) {
            val rollbackTargets = ArrayList<Section>()
            failed?.let { if (it !in applied) rollbackTargets.add(it) }
            for (section in applied.asReversed()) if (section !in rollbackTargets) rollbackTargets.add(section)
            var rollbackOk = true
            withContext(NonCancellable) {
                for (section in rollbackTargets) {
                    val undo = runCatching { writeSection(section, before) }
                    if (undo.isFailure) rollbackOk = false
                }
            }
            if (t is CancellationException) throw t
            val message = if (rollbackOk) {
                "복원에 실패해 기존 데이터를 그대로 유지했어요."
            } else {
                "복원에 실패했고 기존 데이터를 완전히 되돌리지 못했어요. 앱을 다시 열어 데이터를 확인해 주세요."
            }
            return BackupRestoreResult.Failure(BackupError(BackupErrorCode.RESTORE_FAILED, message, t.message))
        }

        return BackupRestoreResult.Success(
            mode = mode,
            schemaVersion = document.schemaVersion,
            appliedCounts = target.counts(),
            warnings = document.warnings
        )
    }

    private suspend fun validInspection(decoded: BackupArchive.Decode.Success): BackupInspection {
        // 지금 기기 데이터 개수는 읽기만 한다(실패해도 미리보기는 백업 개수로 계속).
        val currentCounts = runCatching { live.readAll().counts() }.getOrElse { BackupCounts() }
        val preview = BackupPreview(
            schemaVersion = decoded.schemaVersion,
            createdAt = decoded.createdAt,
            counts = decoded.snapshot.counts(),
            currentCounts = currentCounts,
            warnings = decoded.warnings
        )
        val document = BackupDocument(
            schemaVersion = decoded.schemaVersion,
            createdAt = decoded.createdAt,
            snapshot = decoded.snapshot,
            warnings = decoded.warnings
        )
        return BackupInspection.Valid(preview, document)
    }

    private suspend fun writeSection(section: Section, snapshot: BackupSnapshot) {
        when (section) {
            Section.FAVORITES -> live.favorites.write(snapshot.favorites)
            Section.POSITIONS -> live.positions.write(snapshot.positions)
            Section.UI_SETTINGS -> live.uiSettings.write(snapshot.uiSettings)
            Section.API_URLS -> live.apiUrls.write(snapshot.apiUrls)
        }
    }

    private enum class Section {
        FAVORITES,
        POSITIONS,
        UI_SETTINGS,
        API_URLS
    }

    /** [input]에서 [BackupArchive.MAX_ARCHIVE_BYTES] + 1 바이트까지 읽는다. 넘치면 null. */
    private fun readArchiveBytes(input: InputStream): ByteArray? {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            if (total > BackupArchive.MAX_ARCHIVE_BYTES) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }
}
