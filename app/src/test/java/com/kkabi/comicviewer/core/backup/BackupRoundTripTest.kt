package com.kkabi.comicviewer.core.backup

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-1 백업 왕복 검증.
 *
 * 실제 섹션 저장소 구현(Fake DataStore/SharedPreferences + 공개 SettingsStore)을 그대로 써서
 * 내보내기 → 미리보기 → 병합/덮어쓰기 복원이 데이터를 그대로 보존하는지 확인한다.
 */
class BackupRoundTripTest {

    @Test
    fun `내보내기와 미리보기는 항목 수와 스키마 버전을 보여 주고 저장소를 바꾸지 않는다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)

        val exported = live.engine.exportBytes()
        assertTrue("내보내기 성공", exported is BackupExportResult.Success)
        exported as BackupExportResult.Success
        assertEquals(SAMPLE_SNAPSHOT.counts(), exported.counts)
        assertEquals(emptyList<String>(), exported.warnings)
        assertEquals(
            listOf("manifest.json", "favorites.json", "reader_positions.json", "ui_settings.json", "api_urls.json"),
            zipEntries(exported.archive).keys.toList()
        )

        live.resetCounts()
        val inspection = live.engine.inspect(exported.archive)
        assertTrue("미리보기 성공", inspection is BackupInspection.Valid)
        inspection as BackupInspection.Valid
        assertEquals(1, inspection.preview.schemaVersion)
        assertEquals(FIXED_TIME, inspection.preview.createdAt)
        assertEquals(SAMPLE_SNAPSHOT.counts(), inspection.preview.counts)
        assertEquals(SAMPLE_SNAPSHOT.counts(), inspection.preview.currentCounts)
        assertEquals(2, inspection.preview.favoriteCount)
        assertEquals(2, inspection.preview.libraryCount)
        assertEquals(2, inspection.preview.readingPositionCount)
        assertEquals(2, inspection.preview.recentChapterCount)
        assertEquals(9, inspection.preview.uiSettingCount)
        assertEquals(2, inspection.preview.apiUrlCount)
        assertTrue(inspection.preview.hasCurrentData)
        assertEquals("미리보기는 저장소에 쓰지 않는다", 0, live.totalWrites)
        assertEquals("미리보기 뒤에도 데이터 그대로", SAMPLE_SNAPSHOT, live.snapshot())
    }

    @Test
    fun `내보낸 백업을 빈 기기에 덮어쓰기 복원하면 원래 데이터와 100퍼센트 같다`() = runBlocking {
        val source = BackupTestLive()
        source.seed(SAMPLE_SNAPSHOT)
        val archive = (source.engine.exportBytes() as BackupExportResult.Success).archive

        val fresh = BackupTestLive()
        val result = fresh.engine.restore(archive, RestoreMode.OVERWRITE)

        assertTrue("복원 성공", result is BackupRestoreResult.Success)
        result as BackupRestoreResult.Success
        assertEquals(RestoreMode.OVERWRITE, result.mode)
        assertEquals(1, result.schemaVersion)
        assertEquals(SAMPLE_SNAPSHOT.counts(), result.appliedCounts)
        assertEquals(SAMPLE_SNAPSHOT, fresh.snapshot())
        assertEquals("주소 반영 뒤 ApiSettings 캐시 갱신", 1, fresh.apiInitCalls)
    }

    @Test
    fun `덮어쓰기 복원은 기존 항목을 지우고 백업 내용만 남긴다`() = runBlocking {
        val source = BackupTestLive()
        source.seed(SAMPLE_SNAPSHOT)
        val archive = (source.engine.exportBytes() as BackupExportResult.Success).archive

        val target = BackupTestLive()
        target.seed(otherSnapshot())

        val result = target.engine.restore(archive, RestoreMode.OVERWRITE)
        assertTrue(result is BackupRestoreResult.Success)
        assertEquals(SAMPLE_SNAPSHOT, target.snapshot())
    }

    @Test
    fun `병합 복원은 기존 데이터를 남기고 같은 항목은 백업 값으로 갱신하며 새 항목은 더한다`() = runBlocking {
        val source = BackupTestLive()
        source.seed(SAMPLE_SNAPSHOT)
        val archive = (source.engine.exportBytes() as BackupExportResult.Success).archive

        val target = BackupTestLive()
        target.seed(otherSnapshot())

        val result = target.engine.restore(archive, RestoreMode.MERGE)
        assertTrue("병합 성공", result is BackupRestoreResult.Success)
        result as BackupRestoreResult.Success
        assertEquals(RestoreMode.MERGE, result.mode)
        val snap = target.snapshot()

        // 즐겨찾기: 기존(9화) 유지, 같은 주소(1화)는 백업 제목으로, 새 항목(2화) 추가
        assertEquals(
            listOf("https://comic.test/9", "https://comic.test/1", "https://comic.test/2"),
            snap.favorites.favorites.map { it.url }
        )
        assertEquals("1화", snap.favorites.favorites[1].title)
        assertEquals(1_000L, snap.favorites.favorites[1].addedAt)

        // 보관함: 기존(8화) 유지 + 백업의 1화·3화 추가
        assertEquals(
            listOf("https://comic.test/8", "https://comic.test/1", "https://comic.test/3"),
            snap.favorites.library.map { it.url }
        )

        // 이어보기 위치: 기존 c 유지, 같은 키 a는 백업 값으로, 새 키 b 추가
        assertEquals(3, snap.positions.positions.size)
        assertEquals(
            3,
            snap.positions.positions.first { it.key == "pos_" + "a".repeat(24) }.index
        )
        assertTrue(snap.positions.positions.any { it.key == "pos_" + "c".repeat(24) && it.index == 5 })
        assertTrue(snap.positions.positions.any { it.key == "pos_" + "b".repeat(24) && it.index == 0 })

        // 최근 기록: 기존 9화 유지 + 백업 1화·2화 추가
        assertEquals(
            listOf("https://comic.test/9", "https://comic.test/1", "https://comic.test/2"),
            snap.positions.recent.map { it.url }
        )

        // 설정: 백업 값이 모든 키를 덮어씀
        assertEquals(SAMPLE_SNAPSHOT.uiSettings, snap.uiSettings)

        // 주소: 기존 K 유지, SITE 갱신, COOK 추가
        assertEquals("https://novel.example.com", snap.apiUrls[ApiUrlSchema.KEY_SITE])
        assertEquals("https://cook.example.com", snap.apiUrls[ApiUrlSchema.KEY_COOK])
        assertEquals("https://k.example.com", snap.apiUrls[ApiUrlSchema.KEY_K])
        assertEquals(3, snap.apiUrls.size)
    }

    @Test
    fun `병합은 이미 있는 항목만 있으면 개수가 늘지 않고 값만 갱신한다`() = runBlocking {
        val source = BackupTestLive()
        source.seed(SAMPLE_SNAPSHOT)
        val archive = (source.engine.exportBytes() as BackupExportResult.Success).archive

        val target = BackupTestLive()
        target.seed(
            BackupSnapshot(
                favorites = FavoritesSection(
                    favorites = listOf(FavoriteEntry("https://comic.test/1", "옛 제목", 5L)),
                    library = emptyList()
                ),
                apiUrls = emptyMap()
            )
        )

        val result = target.engine.restore(archive, RestoreMode.MERGE)
        assertTrue(result is BackupRestoreResult.Success)
        val snap = target.snapshot()
        val favorite = snap.favorites.favorites.single { it.url == "https://comic.test/1" }
        assertEquals("1화", favorite.title)
        assertEquals(1_000L, favorite.addedAt)
        // 백업에 있던 2화가 더해져 총 2개
        assertEquals(2, snap.favorites.favorites.size)
    }

    @Test
    fun `손으로 만든 v1 샘플 백업을 읽어 복원한다`() = runBlocking {
        val favoritesJson =
            """{"schemaVersion":1,"store":"favorites","favorites":[{"url":"https://sample.test/a?quality=high","title":"샘플 \"작품\"","addedAt":1700000000000}],"library":[{"url":"https://sample.test/b","title":"보관함","addedAt":1,"lastReadAt":2,"finished":true}]}"""
        val positionsJson =
            """{"schemaVersion":1,"store":"reader_positions","positions":[{"key":"pos_0123456789abcdef01234567","index":4,"total":12,"updatedAt":1700000000001}],"recent":[{"url":"https://sample.test/a","title":"샘플","index":4,"total":12,"updatedAt":1700000000002}]}"""
        val uiJson =
            """{"schemaVersion":1,"store":"ui_settings","entries":{"theme_mode":{"type":"string","value":"LIGHT"},"language":{"type":"string","value":"EN"},"default_mode":{"type":"string","value":"DOUBLE"},"split_order":{"type":"string","value":"LR"},"rotation_degrees":{"type":"int","value":180},"hide_small_images":{"type":"bool","value":true},"keep_screen_on":{"type":"bool","value":false},"tap_zone_guide":{"type":"bool","value":false}}}"""
        val apiJson =
            """{"schemaVersion":1,"store":"api_urls","entries":{"novel_site_origin":"HTTPS://Novel.Example.COM/"}}"""

        val files = linkedMapOf(
            BackupArchive.FAVORITES_FILE to favoritesJson.toByteArray(Charsets.UTF_8),
            BackupArchive.POSITIONS_FILE to positionsJson.toByteArray(Charsets.UTF_8),
            BackupArchive.UI_SETTINGS_FILE to uiJson.toByteArray(Charsets.UTF_8),
            BackupArchive.API_URLS_FILE to apiJson.toByteArray(Charsets.UTF_8)
        )
        val archive = archiveWith(files)

        val live = BackupTestLive()
        val inspection = live.engine.inspect(archive)
        assertTrue("v1 샘플 검사 성공", inspection is BackupInspection.Valid)
        inspection as BackupInspection.Valid
        assertEquals(1, inspection.preview.schemaVersion)
        assertEquals(1, inspection.preview.favoriteCount)
        assertEquals(1, inspection.preview.libraryCount)
        assertEquals(1, inspection.preview.readingPositionCount)
        assertEquals(1, inspection.preview.recentChapterCount)
        assertEquals(8, inspection.preview.uiSettingCount)
        assertEquals(1, inspection.preview.apiUrlCount)

        val result = live.engine.restore(archive, RestoreMode.OVERWRITE)
        assertTrue(result is BackupRestoreResult.Success)
        val snap = live.snapshot()
        assertEquals(listOf("https://sample.test/a?quality=high"), snap.favorites.favorites.map { it.url })
        assertEquals("샘플 \"작품\"", snap.favorites.favorites.single().title)
        assertTrue(snap.favorites.library.single().finished)
        assertEquals(4, snap.positions.positions.single().index)
        assertEquals("https://novel.example.com", snap.apiUrls[ApiUrlSchema.KEY_SITE])
        assertEquals(StoredValue.Str("LIGHT"), snap.uiSettings["theme_mode"])
        assertEquals(StoredValue.IntVal(180), snap.uiSettings["rotation_degrees"])
        assertFalse(snap.uiSettings.containsKey("last_reader_mode"))
    }

    @Test
    fun `토큰처럼 보이는 쿼리가 있는 링크는 경고하되 값을 노출하지 않는다`() = runBlocking {
        val secretUrl = "https://comic.test/read?token=SECRET_TOKEN_XYZ"
        val snapshot = BackupSnapshot(
            favorites = FavoritesSection(
                favorites = listOf(FavoriteEntry(secretUrl, "비밀 링크", 1L)),
                library = emptyList()
            )
        )
        val live = BackupTestLive()
        live.seed(snapshot)

        val exported = live.engine.exportBytes() as BackupExportResult.Success
        assertEquals(1, exported.warnings.size)
        assertTrue(exported.warnings.single().contains("토큰"))
        assertFalse(exported.warnings.single().contains("SECRET_TOKEN_XYZ"))

        val inspected = live.engine.inspect(exported.archive) as BackupInspection.Valid
        assertEquals(exported.warnings, inspected.preview.warnings)
        assertFalse(inspected.preview.warnings.joinToString().contains("SECRET_TOKEN_XYZ"))
    }

    @Test
    fun `같은 백업을 두 번 복원해도 결과가 같다`() = runBlocking {
        val source = BackupTestLive()
        source.seed(SAMPLE_SNAPSHOT)
        val archive = (source.engine.exportBytes() as BackupExportResult.Success).archive

        val target = BackupTestLive()
        target.seed(otherSnapshot())
        assertTrue(target.engine.restore(archive, RestoreMode.OVERWRITE) is BackupRestoreResult.Success)
        val once = target.snapshot()
        assertTrue(target.engine.restore(archive, RestoreMode.OVERWRITE) is BackupRestoreResult.Success)
        assertEquals(once, target.snapshot())
    }

    /** 기존 데이터가 섞여 있는 저장소(병합·덮어쓰기 비교용). */
    private fun otherSnapshot(): BackupSnapshot = BackupSnapshot(
        favorites = FavoritesSection(
            favorites = listOf(
                FavoriteEntry("https://comic.test/9", "9화", 900L),
                FavoriteEntry("https://comic.test/1", "옛 1화", 10L)
            ),
            library = listOf(LibraryEntry("https://comic.test/8", "8화", 800L, 900L, finished = true))
        ),
        positions = PositionsSection(
            positions = listOf(
                PositionEntry("pos_" + "a".repeat(24), 1, 10, 100L),
                PositionEntry("pos_" + "c".repeat(24), 5, 30, 200L)
            ),
            recent = listOf(RecentEntry("https://comic.test/9", "9화", 5, 30, 200L))
        ),
        uiSettings = linkedMapOf(
            "theme_mode" to StoredValue.Str("LIGHT"),
            "language" to StoredValue.Str("EN")
        ),
        apiUrls = linkedMapOf(
            ApiUrlSchema.KEY_SITE to "https://target.example.com",
            ApiUrlSchema.KEY_K to "https://k.example.com"
        )
    )
}
