package com.kkabi.comicviewer.ui.home

import com.kkabi.comicviewer.core.backup.BackupCounts
import com.kkabi.comicviewer.core.backup.BackupError
import com.kkabi.comicviewer.core.backup.BackupErrorCode
import com.kkabi.comicviewer.core.backup.BackupExportResult
import com.kkabi.comicviewer.core.backup.BackupPreview
import com.kkabi.comicviewer.core.backup.BackupRestoreResult
import com.kkabi.comicviewer.core.backup.RestoreMode
import com.kkabi.comicviewer.ui.i18n.ApiSettingsStrings
import com.kkabi.comicviewer.ui.i18n.BackupUiStrings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * P0-1 「전체 데이터 백업 및 복원」 UI(`BackupSection`·`BackupUi`·`BackupUiStrings`)의
 * 순수 로직과 Compose 연결 지점을 JVM에서 고정한다.
 *
 * Android 런타임(ActivityResult·ContentResolver·DataStore)이 필요한 SAF·엔진 실행은 여기서 실행하지 않고,
 * 컴파일된 클래스에서 계약(SAF 계약·applicationContext·IO·스트림 use·전역 스코프 없음)을 확인한다.
 */
class BackupUiTest {

    private val seoul = ZoneId.of("Asia/Seoul")

    // ---------------------------------------------------------------- 파일 이름

    @Test
    fun `backupFileName은 clickviewer-backup-YYYYMMDD-HHmm zip 형식이다`() {
        val time = ZonedDateTime.of(2026, 12, 21, 6, 5, 0, 0, seoul).toInstant().toEpochMilli()
        assertEquals("clickviewer-backup-20261221-0605.zip", BackupUi.backupFileName(time, seoul))
    }

    @Test
    fun `backupFileName은 한 자리 월 일 시 분을 0으로 채운다`() {
        val time = ZonedDateTime.of(2026, 1, 2, 3, 4, 59, 999_000_000, seoul).toInstant().toEpochMilli()
        assertEquals("clickviewer-backup-20260102-0304.zip", BackupUi.backupFileName(time, seoul))
        val midnight = ZonedDateTime.of(2026, 2, 3, 0, 0, 0, 0, seoul).toInstant().toEpochMilli()
        assertEquals("clickviewer-backup-20260203-0000.zip", BackupUi.backupFileName(midnight, seoul))
    }

    @Test
    fun `기본 시간대의 backupFileName도 확장자와 접두어를 지킨다`() {
        val name = BackupUi.backupFileName(0L)
        assertTrue(name.startsWith(BackupUi.FILE_PREFIX))
        assertTrue(name.endsWith(".zip"))
        assertEquals(BackupUi.FILE_PREFIX.length + "20261221-0605".length + ".zip".length, name.length)
    }

    @Test
    fun `SAF 형식 상수는 ZIP 저장과 복원 선택 목록을 그대로 쓴다`() {
        assertEquals("application/zip", BackupUi.MIME_ZIP)
        assertEquals(
            listOf("application/zip", "application/octet-stream", "*/*"),
            BackupUi.OPEN_MIME_TYPES.toList()
        )
    }

    // ---------------------------------------------------------------- 미리보기 모델

    private fun preview(
        counts: BackupCounts = BackupCounts(2, 3, 4, 5, 6, 7),
        current: BackupCounts = BackupCounts(1, 0, 2, 0, 9, 1),
        warnings: List<String> = emptyList()
    ) = BackupPreview(
        schemaVersion = 1,
        createdAt = ZonedDateTime.of(2026, 12, 21, 6, 5, 0, 0, seoul).toInstant().toEpochMilli(),
        counts = counts,
        currentCounts = current,
        warnings = warnings
    )

    @Test
    fun `previewUi는 항목 6개를 백업 개수와 나란히 정리한다`() {
        val ui = BackupUi.previewUi(preview(warnings = listOf("주의 하나", "주의 둘")), seoul)
        assertEquals("2026-12-21 06:05", ui.createdAtText)
        assertEquals(1, ui.schemaVersion)
        assertEquals(
            listOf(
                BackupUi.BackupCountRow("즐겨찾기", 2, 1),
                BackupUi.BackupCountRow("보관함", 3, 0),
                BackupUi.BackupCountRow("이어보기 위치", 4, 2),
                BackupUi.BackupCountRow("최근 기록", 5, 0),
                BackupUi.BackupCountRow("화면 설정", 6, 9),
                BackupUi.BackupCountRow("주소 설정", 7, 1)
            ),
            ui.rows
        )
        assertEquals(27, ui.backupTotal)
        assertEquals(13, ui.currentTotal)
        assertTrue(ui.hasCurrentData)
        assertTrue(ui.currentSummary.contains("즐겨찾기 1"))
        assertTrue(ui.currentSummary.contains("주소 설정 1"))
        assertEquals(listOf("주의 하나", "주의 둘"), ui.warnings)
    }

    @Test
    fun `기기가 비어 있으면 hasCurrentData가 거짓이고 현재 요약도 0이다`() {
        val ui = BackupUi.previewUi(
            preview(counts = BackupCounts(0, 0, 0, 0, 0, 0), current = BackupCounts()),
            seoul
        )
        assertEquals(0, ui.backupTotal)
        assertEquals(0, ui.currentTotal)
        assertFalse(ui.hasCurrentData)
        assertTrue(ui.rows.all { it.backupCount == 0 && it.currentCount == 0 })
        assertTrue(ui.warnings.isEmpty())
    }

    @Test
    fun `formatCreatedAt은 0 이하를 알 수 없음으로 바꾼다`() {
        assertEquals(BackupUiStrings.previewUnknownDate, BackupUi.formatCreatedAt(0L, seoul))
        assertEquals(BackupUiStrings.previewUnknownDate, BackupUi.formatCreatedAt(-5L, seoul))
        assertEquals(
            "2026-01-02 03:04",
            BackupUi.formatCreatedAt(
                ZonedDateTime.of(2026, 1, 2, 3, 4, 0, 0, seoul).toInstant().toEpochMilli(),
                seoul
            )
        )
    }

    // ---------------------------------------------------------------- 복원 방식·결과 문장

    @Test
    fun `복원 방식 두 가지는 이름과 설명이 뚜렷하게 다르다`() {
        val merge = BackupUi.restoreModeLabel(RestoreMode.MERGE)
        val overwrite = BackupUi.restoreModeLabel(RestoreMode.OVERWRITE)
        assertEquals("병합 복원 (MERGE)", merge)
        assertEquals("덮어쓰기 복원 (OVERWRITE)", overwrite)
        assertNotEquals(merge, overwrite)
        assertEquals(BackupUiStrings.mergeHint, BackupUi.restoreModeHint(RestoreMode.MERGE))
        assertEquals(BackupUiStrings.overwriteHint, BackupUi.restoreModeHint(RestoreMode.OVERWRITE))
        assertNotEquals(
            BackupUi.restoreModeHint(RestoreMode.MERGE),
            BackupUi.restoreModeHint(RestoreMode.OVERWRITE)
        )
    }

    @Test
    fun `errorText는 엔진 메시지를 먼저 쓰고 비었을 때만 코드별 문구를 쓴다`() {
        assertEquals(
            "백업 파일이 너무 커요.",
            BackupUi.errorText(BackupError(BackupErrorCode.LIMIT_EXCEEDED, "백업 파일이 너무 커요."))
        )
        assertEquals(
            BackupUi.errorFallback(BackupErrorCode.INVALID_ZIP),
            BackupUi.errorText(BackupError(BackupErrorCode.INVALID_ZIP, ""))
        )
        assertEquals(
            BackupUi.errorFallback(BackupErrorCode.IO_ERROR),
            BackupUi.errorText(BackupError(BackupErrorCode.IO_ERROR, "   "))
        )
        // 모든 오류 코드에 빈 문구가 아닌 기본 안내가 있다.
        for (code in BackupErrorCode.entries) {
            assertTrue("빈 기본 문구: $code", BackupUi.errorFallback(code).isNotBlank())
        }
    }

    @Test
    fun `exportResultMessage는 성공 개수와 실패 이유를 알려 준다`() {
        val ok = BackupExportResult.Success(
            archive = ByteArray(0),
            counts = BackupCounts(1, 2, 3, 4, 5, 6),
            warnings = emptyList()
        )
        assertTrue(BackupUi.exportResultMessage(ok).contains("21"))
        val fail = BackupExportResult.Failure(
            BackupError(BackupErrorCode.IO_ERROR, "백업 파일을 저장하지 못했어요.")
        )
        val failText = BackupUi.exportResultMessage(fail)
        assertTrue(failText.startsWith(BackupUiStrings.exportFailed))
        assertTrue(failText.contains("백업 파일을 저장하지 못했어요."))
    }

    @Test
    fun `restoreResultMessage는 병합과 덮어쓰기 문장을 구분하고 실패 이유를 담는다`() {
        val merge = BackupRestoreResult.Success(
            mode = RestoreMode.MERGE,
            schemaVersion = 1,
            appliedCounts = BackupCounts(2, 2, 2, 0, 0, 0),
            warnings = emptyList()
        )
        val overwrite = BackupRestoreResult.Success(
            mode = RestoreMode.OVERWRITE,
            schemaVersion = 1,
            appliedCounts = BackupCounts(3, 3, 3, 0, 0, 0),
            warnings = emptyList()
        )
        assertEquals("병합 복원을 마쳤어요. 기기에 남은 항목은 6개예요.", BackupUi.restoreResultMessage(merge))
        assertEquals("덮어쓰기 복원을 마쳤어요. 기기에 남은 항목은 9개예요.", BackupUi.restoreResultMessage(overwrite))
        val fail = BackupRestoreResult.Failure(
            BackupError(BackupErrorCode.RESTORE_FAILED, "복원에 실패해 기존 데이터를 그대로 유지했어요.")
        )
        val failText = BackupUi.restoreResultMessage(fail)
        assertTrue(failText.startsWith(BackupUiStrings.restoreFailed))
        assertTrue(failText.contains("기존 데이터를 그대로 유지했어요."))
    }

    // ---------------------------------------------------------------- 문구

    @Test
    fun `BackupUiStrings는 빈 문구 없이 포함 제외 항목과 모드 이름을 구분해 담는다`() {
        val values = BackupUiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(BackupUiStrings) as String }
        assertTrue(values.isNotEmpty())
        assertTrue(values.none { it.isBlank() })
        assertTrue(values.contains("전체 데이터 백업 및 복원"))
        assertTrue(values.contains("포함"))
        assertTrue(values.contains("제외"))
        assertTrue(BackupUiStrings.includedItems.contains("즐겨찾기"))
        assertTrue(BackupUiStrings.includedItems.contains("읽던 위치"))
        assertTrue(BackupUiStrings.includedItems.contains("화면 설정"))
        assertTrue(BackupUiStrings.includedItems.contains("주소 설정"))
        assertTrue(BackupUiStrings.excludedItems.contains("API 키"))
        assertTrue(BackupUiStrings.excludedItems.contains("쿠키"))
        assertTrue(BackupUiStrings.mergeTitle.contains("MERGE"))
        assertTrue(BackupUiStrings.overwriteTitle.contains("OVERWRITE"))
    }

    @Test
    fun `전체 백업 구역 제목은 API·링크 수정의 주소 설정 백업과 겹치지 않는다`() {
        assertNotEquals(BackupUiStrings.sectionTitle, ApiSettingsStrings.sectionTitle)
        assertNotEquals(BackupUiStrings.sectionTitle, ApiSettingsStrings.backupViewButton)
        assertNotEquals(BackupUiStrings.sectionTitle, ApiSettingsStrings.backupDialogTitle)
        assertNotEquals(BackupUiStrings.sectionTitle, ApiSettingsStrings.restoreTitle)
        assertTrue(BackupUiStrings.addressBackupNote.contains("주소 설정 백업"))
        assertTrue(BackupUiStrings.previewTitle.contains("백업"))
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 계약(SAF·IO·누수)

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = BackupUiTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/${it}.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.ISO_8859_1))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.ISO_8859_1)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }

    @Test
    fun `BackupSection은 SAF 두 계약과 백업 엔진 API를 Compose에서 연결한다`() {
        val section = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "BackupSectionKt",
            "BackupBusy"
        )
        for (needle in listOf(
            "androidx/activity/result/contract/ActivityResultContracts\$CreateDocument",
            "androidx/activity/result/contract/ActivityResultContracts\$OpenDocument",
            "rememberLauncherForActivityResult",
            "rememberCoroutineScope",
            "getApplicationContext",
            "getContentResolver",
            "openOutputStream",
            "openInputStream",
            "AndroidBackup",
            "exportTo",
            "inspect",
            "restore",
            "BackupInspection\$Valid",
            "BackupInspection\$Invalid",
            "BackupRestoreResult\$Success",
            "BackupRestoreResult\$Failure",
            "RestoreMode",
            "Dispatchers",
            "withContext",
            "BackupUi",
            "BackupPreviewDialog",
            "OverwriteConfirmDialog"
        )) {
            assertTrue("컴파일된 BackupSection에 누락: $needle", section.contains(needle))
        }
        // 전역 스코프·Activity 직접 참조가 없어야 한다(RAM 누수 방지).
        assertFalse(section.contains("GlobalScope"))
        assertFalse(section.contains("Landroid/app/Activity;"))
        assertFalse(section.contains("androidx/compose/runtime/saveable"))
    }

    @Test
    fun `BackupSection 대화상자·진행 표시 컴포저블이 파일 안에 컴파일돼 있다`() {
        val methods = Class.forName("com.kkabi.comicviewer.ui.home.BackupSectionKt")
            .declaredMethods.map { it.name }.toSet()
        for (name in listOf(
            "BackupSection", "BackupActionRow", "BackupPreviewDialog",
            "BackupDialogButton", "OverwriteConfirmDialog"
        )) {
            assertTrue("누락된 컴포저블: $name", methods.contains(name))
        }
        val section = compiledTexts("com/kkabi/comicviewer/ui/home", "BackupSectionKt")
        assertTrue(section.contains("CircularProgressIndicator"))
        assertTrue(section.contains("AlertDialog"))
        assertTrue(section.contains("BackupUiStrings"))
    }

    @Test
    fun `BackupUi 모델 클래스는 ZIP 두 형식과 파일 이름 접두어를 담고 있다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/home", "BackupUi")
        assertTrue(text.contains("application/zip"))
        assertTrue(text.contains("application/octet-stream"))
        assertTrue(text.contains("*/*"))
        assertTrue(text.contains("clickviewer-backup-"))
    }

    @Test
    fun `HomeSettingsSheet는 BackupSection을 넣고 복원 뒤 상태를 갱신한다`() {
        val sheet = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeSettingsSheetKt")
        assertTrue(sheet.contains("BackupSection"))
        assertTrue(sheet.contains("reloadAfterBackup"))
        assertTrue(sheet.contains("ApiSettingsSection"))
    }

    @Test
    fun `ReaderViewModel은 복원 뒤 최근 기록을 다시 읽는 메서드를 가진다`() {
        val methods = Class.forName("com.kkabi.comicviewer.ui.ReaderViewModel")
            .declaredMethods.map { it.name }.toSet()
        assertTrue(methods.contains("reloadAfterBackup"))
    }
}
