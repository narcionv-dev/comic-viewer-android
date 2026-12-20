package com.kkabi.comicviewer.core.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-1 깨진 백업·상위 버전·변조 파일 거부와 복원 실패 롤백 검증.
 *
 * 모든 거부 경우에 **저장소에 쓰기 0회**, 기존 데이터 불변을 함께 확인한다.
 */
class BackupInvalidArchiveTest {

    private suspend fun exportedArchive(): ByteArray {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)
        return (live.engine.exportBytes() as BackupExportResult.Success).archive
    }

    private suspend fun assertRejected(bytes: ByteArray, code: BackupErrorCode) {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)
        val before = live.snapshot()
        live.resetCounts()

        val inspection = live.engine.inspect(bytes)
        assertTrue("검사 거부($code)", inspection is BackupInspection.Invalid)
        assertEquals(code, (inspection as BackupInspection.Invalid).error.code)
        assertEquals("검사는 쓰지 않는다", 0, live.totalWrites)

        val restore = live.engine.restore(bytes, RestoreMode.OVERWRITE)
        assertTrue("복원 거부($code)", restore is BackupRestoreResult.Failure)
        assertEquals(code, (restore as BackupRestoreResult.Failure).error.code)
        assertEquals("거부된 복원은 쓰지 않는다", 0, live.totalWrites)
        assertEquals("기존 데이터 불변", before, live.snapshot())
    }

    @Test
    fun `빈 파일은 EMPTY_ARCHIVE로 거부한다`() = runBlocking {
        assertRejected(ByteArray(0), BackupErrorCode.EMPTY_ARCHIVE)
    }

    @Test
    fun `ZIP이 아닌 파일은 INVALID_ZIP으로 거부한다`() = runBlocking {
        assertRejected("이건 백업 파일이 아니에요".toByteArray(Charsets.UTF_8), BackupErrorCode.INVALID_ZIP)
    }

    @Test
    fun `망가진 ZIP 헤더는 INVALID_ZIP으로 거부한다`() = runBlocking {
        assertRejected("PK\u0003\u0004broken-bytes".toByteArray(Charsets.ISO_8859_1), BackupErrorCode.INVALID_ZIP)
    }

    @Test
    fun `압축 안에 경로가 있는 항목은 INVALID_ZIP으로 거부한다`() = runBlocking {
        val bytes = buildZip(listOf("../evil.json" to "x".toByteArray()))
        assertRejected(bytes, BackupErrorCode.INVALID_ZIP)
    }

    @Test
    fun `허용 크기를 넘는 파일은 LIMIT_EXCEEDED로 거부한다`() = runBlocking {
        val huge = ByteArray(BackupArchive.MAX_ARCHIVE_BYTES + 1)
        huge[0] = 'P'.code.toByte()
        huge[1] = 'K'.code.toByte()
        assertRejected(huge, BackupErrorCode.LIMIT_EXCEEDED)
    }

    @Test
    fun `상위 스키마 버전 백업은 거부한다`() = runBlocking {
        val archive = exportedArchive()
        val edited = editManifest(archive) { it["schemaVersion"] = 99L }
        assertRejected(edited, BackupErrorCode.UNSUPPORTED_SCHEMA_VERSION)
    }

    @Test
    fun `스키마 버전이 0이거나 문자열이면 거부한다`() = runBlocking {
        val archive = exportedArchive()
        assertRejected(editManifest(archive) { it["schemaVersion"] = 0L }, BackupErrorCode.INVALID_SCHEMA_VERSION)
        assertRejected(editManifest(archive) { it["schemaVersion"] = "1" }, BackupErrorCode.INVALID_MANIFEST)
    }

    @Test
    fun `다른 앱이나 다른 형식의 manifest는 거부한다`() = runBlocking {
        val archive = exportedArchive()
        assertRejected(editManifest(archive) { it["format"] = "other-app" }, BackupErrorCode.INVALID_MANIFEST)
        assertRejected(editManifest(archive) { it["app"] = "com.other.app" }, BackupErrorCode.INVALID_MANIFEST)
    }

    @Test
    fun `manifest가 없으면 MISSING_MANIFEST로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        val manifest = buildManifest(files)
        // manifest 없이 데이터 파일만 담는다.
        val withoutManifest = buildZip(files.map { it.key to it.value })
        assertTrue(manifest.isNotEmpty())
        assertRejected(withoutManifest, BackupErrorCode.MISSING_MANIFEST)
    }

    @Test
    fun `필요한 데이터 파일이 빠지면 MISSING_FILE로 거부한다`() = runBlocking {
        val entries = zipEntries(exportedArchive()).toMutableMap()
        entries.remove(BackupArchive.FAVORITES_FILE)
        val bytes = rebuildEntries(entries)
        assertRejected(bytes, BackupErrorCode.MISSING_FILE)
    }

    @Test
    fun `내용을 몰래 바꾸면 CHECKSUM_MISMATCH로 거부한다`() = runBlocking {
        val entries = zipEntries(exportedArchive()).toMutableMap()
        val favorites = entries.getValue(BackupArchive.FAVORITES_FILE)
        entries[BackupArchive.FAVORITES_FILE] = favorites + " ".toByteArray()
        val bytes = rebuildEntries(entries) // manifest 체크섬은 그대로
        assertRejected(bytes, BackupErrorCode.CHECKSUM_MISMATCH)
    }

    @Test
    fun `압축을 풀었을 때 너무 큰 항목은 LIMIT_EXCEEDED로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.FAVORITES_FILE] = ByteArray(BackupArchive.MAX_ENTRY_BYTES + 1)
        assertRejected(archiveWith(files), BackupErrorCode.LIMIT_EXCEEDED)
    }

    @Test
    fun `예상하지 못한 항목이 들어 있으면 UNEXPECTED_FILE로 거부한다`() = runBlocking {
        val entries = zipEntries(exportedArchive())
        val extra = entries.toMutableMap()
        extra["firecrawl.json"] = "{}".toByteArray()
        val bytes = rebuildEntries(LinkedHashMap(extra))
        assertRejected(bytes, BackupErrorCode.UNEXPECTED_FILE)
    }

    @Test
    fun `JSON이 깨진 데이터 파일은 INVALID_JSON으로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.FAVORITES_FILE] = "{not-json".toByteArray()
        val bytes = archiveWith(files)
        assertRejected(bytes, BackupErrorCode.INVALID_JSON)
    }

    @Test
    fun `필수 항목이 빠진 내용은 INVALID_CONTENT로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.FAVORITES_FILE] =
            """{"schemaVersion":1,"store":"favorites","favorites":[{"title":"주소 없음","addedAt":1}],"library":[]}"""
                .toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_CONTENT)
    }

    @Test
    fun `저장소 이름이 다르면 INVALID_CONTENT로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.FAVORITES_FILE] =
            """{"schemaVersion":1,"store":"other","favorites":[],"library":[]}""".toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_CONTENT)
    }

    @Test
    fun `데이터 파일과 manifest의 스키마 버전이 다르면 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.FAVORITES_FILE] =
            """{"schemaVersion":0,"store":"favorites","favorites":[],"library":[]}""".toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_SCHEMA_VERSION)

        files[BackupArchive.FAVORITES_FILE] =
            """{"schemaVersion":2,"store":"favorites","favorites":[],"library":[]}""".toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.UNSUPPORTED_SCHEMA_VERSION)
    }

    @Test
    fun `백업 안의 주소가 HTTPS 도메인이 아니면 INVALID_URL로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.API_URLS_FILE] =
            """{"schemaVersion":1,"store":"api_urls","entries":{"novel_site_origin":"http://insecure.example.com"}}"""
                .toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_URL)

        files[BackupArchive.API_URLS_FILE] =
            """{"schemaVersion":1,"store":"api_urls","entries":{"novel_site_origin":"https://example.com/path"}}"""
                .toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_URL)
    }

    @Test
    fun `두 만화 사이트 주소가 충돌하면 INVALID_URL로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.API_URLS_FILE] =
            """{"schemaVersion":1,"store":"api_urls","entries":{"comic_cook_page_origin":"https://same.example.com","comic_k_page_origin":"https://same.example.com"}}"""
                .toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_URL)
    }

    @Test
    fun `설정 값의 타입이나 허용 값이 틀리면 INVALID_CONTENT로 거부한다`() = runBlocking {
        val files = dataFilesOf(exportedArchive())
        files[BackupArchive.UI_SETTINGS_FILE] =
            """{"schemaVersion":1,"store":"ui_settings","entries":{"rotation_degrees":{"type":"int","value":45}}}"""
                .toByteArray(Charsets.UTF_8)
        assertRejected(archiveWith(files), BackupErrorCode.INVALID_CONTENT)
    }

    // ---------------------------------------------------------------- 복원 실패 롤백

    @Test
    fun `설정 저장 중 실패하면 이미 쓴 즐겨찾기·위치와 부분 설정까지 원래대로 되돌린다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)
        val before = live.snapshot()

        val backupSnapshot = SAMPLE_SNAPSHOT.copy(
            favorites = FavoritesSection(
                favorites = SAMPLE_SNAPSHOT.favorites.favorites + FavoriteEntry("https://comic.test/new", "새 작품", 9_000L),
                library = SAMPLE_SNAPSHOT.favorites.library
            ),
            positions = PositionsSection(
                positions = SAMPLE_SNAPSHOT.positions.positions + PositionEntry("pos_" + "d".repeat(24), 7, 70, 7_000L),
                recent = SAMPLE_SNAPSHOT.positions.recent
            ),
            uiSettings = SAMPLE_SNAPSHOT.uiSettings + ("theme_mode" to StoredValue.Str("LIGHT")),
            apiUrls = linkedMapOf(ApiUrlSchema.KEY_SITE to "https://other.example.com")
        )
        val archive = BackupArchive.encode(backupSnapshot, FIXED_TIME, null)

        // 설정 쓰기가 부분 반영(theme LIGHT) 뒤 한 번 실패하도록 만든다.
        val failingUi = OneShotFailingSectionStore(
            live.rawUi,
            mapOf("theme_mode" to StoredValue.Str("LIGHT"))
        )
        val engine = BackupEngine(
            BackupLiveStores(live.favoritesStore, live.positionsStore, failingUi, live.apiStore),
            clock = { FIXED_TIME }
        )

        val result = engine.restore(archive, RestoreMode.OVERWRITE)
        assertTrue("복원 실패여야 한다", result is BackupRestoreResult.Failure)
        result as BackupRestoreResult.Failure
        assertEquals(BackupErrorCode.RESTORE_FAILED, result.error.code)
        assertTrue(result.error.message.contains("그대로 유지"))

        val after = live.snapshot()
        assertEquals("모든 저장소가 원래 데이터로 돌아와야 한다", before, after)
        assertEquals(StoredValue.Str("DARK"), after.uiSettings["theme_mode"])
        assertEquals(SAMPLE_SNAPSHOT.favorites.favorites, after.favorites.favorites)
        assertEquals(SAMPLE_SNAPSHOT.positions.positions, after.positions.positions)
        assertEquals(SAMPLE_SNAPSHOT.apiUrls, after.apiUrls)
    }

    @Test
    fun `첫 저장소에서 실패하면 뒤 저장소는 건드리지 않고 기존 데이터를 지킨다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)
        val before = live.snapshot()

        val backupSnapshot = SAMPLE_SNAPSHOT.copy(
            favorites = FavoritesSection(
                favorites = SAMPLE_SNAPSHOT.favorites.favorites + FavoriteEntry("https://comic.test/new", "새 작품", 9_000L),
                library = SAMPLE_SNAPSHOT.favorites.library
            )
        )
        val archive = BackupArchive.encode(backupSnapshot, FIXED_TIME, null)

        val failingFavorites = object : BackupSectionStore<FavoritesSection> {
            override suspend fun read(): FavoritesSection = live.favoritesStore.read()
            override suspend fun write(value: FavoritesSection) {
                throw IllegalStateException("boom")
            }
        }
        val engine = BackupEngine(
            BackupLiveStores(failingFavorites, live.positionsStore, live.uiStore, live.apiStore),
            clock = { FIXED_TIME }
        )
        live.resetCounts()

        val result = engine.restore(archive, RestoreMode.OVERWRITE)
        assertTrue(result is BackupRestoreResult.Failure)
        assertEquals(BackupErrorCode.RESTORE_FAILED, (result as BackupRestoreResult.Failure).error.code)
        assertEquals("뒤 저장소에는 쓰지 않는다", 0, live.positionsStore.writes + live.uiStore.writes + live.apiStore.writes)
        assertEquals(before, live.snapshot())
    }

    // ---------------------------------------------------------------- 도우미

    private fun editManifest(archive: ByteArray, edit: (MutableMap<String, Any?>) -> Unit): ByteArray {
        val entries = zipEntries(archive)
        val parsed = BackupJson.parse(entries.getValue(BackupArchive.MANIFEST).toString(Charsets.UTF_8)) as Map<*, *>
        val manifest = LinkedHashMap<String, Any?>()
        for ((k, v) in parsed) manifest[k as String] = v
        edit(manifest)
        val rebuilt = LinkedHashMap<String, ByteArray>()
        rebuilt[BackupArchive.MANIFEST] = BackupJson.stringify(manifest).toByteArray(Charsets.UTF_8)
        for ((name, data) in entries) {
            if (name == BackupArchive.MANIFEST) continue
            rebuilt[name] = data
        }
        return rebuildEntries(rebuilt)
    }

    private fun rebuildEntries(entries: Map<String, ByteArray>): ByteArray {
        val ordered = ArrayList<Pair<String, ByteArray>>()
        entries[BackupArchive.MANIFEST]?.let { ordered.add(BackupArchive.MANIFEST to it) }
        for (name in BackupArchive.DATA_FILES) {
            entries[name]?.let { ordered.add(name to it) }
        }
        for ((name, data) in entries) {
            if (name != BackupArchive.MANIFEST && name !in BackupArchive.DATA_FILES) ordered.add(name to data)
        }
        return buildZip(ordered)
    }
}
