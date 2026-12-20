package com.kkabi.comicviewer.core.backup

import com.kkabi.comicviewer.ui.viewer.FakeSharedPreferences
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P0-1 보안 검증 — 비밀값은 백업 파일로 나가지도, 백업 파일에서 저장소로 들어오지도 않는다.
 *
 * 허용 목록(`favorites_json`·`library_json`, `pos_*`·`recent_json`, `ui_settings` 9키,
 * `kkabi_api_settings_v1` 주소 4키) 밖의 키는 내보내기에서 빠지고, 복원 파일에 있어도 무시·경고한다.
 * Firecrawl API 키·옵션·쿠키·토큰은 어느 단계에서도 읽거나 쓰지 않는다.
 */
class BackupSecurityTest {

    private val secret = "FC_SECRET_KEY_9f8e7d6c5b4a3210"

    @Test
    fun `내보내기 ZIP에는 허용 목록 밖 비밀값이 절대 들어가지 않는다`() = runBlocking {
        val live = BackupTestLive()
        live.seed(SAMPLE_SNAPSHOT)

        // 살아 있는 DataStore들에 허용 목록 밖 키(비밀값처럼 보이는 값)를 심어 둔다.
        live.putExtraFavorites("firecrawl_api_key", secret)
        live.putExtraFavorites("cookie_header", secret)
        live.putExtraPositions("token", secret)
        live.putExtraUi("firecrawl_api_key", secret)
        live.putExtraUi("google_oauth_token", secret)
        live.apiPrefs.edit()
            .putString("previous_novel_site_origin", "https://old.example.com")
            .putString("firecrawl_api_key", secret)
            .putString("session_cookie", secret)
            .apply()
        // 별도 파일(firecrawl_options)에 Firecrawl 옵션이 있어도 엔진이 열지 않는다(참고용 가짜).
        val firecrawlPrefs = FakeSharedPreferences()
        firecrawlPrefs.edit().putBoolean("enabled", true).putString("api_key", secret).apply()

        val exported = live.engine.exportBytes() as BackupExportResult.Success
        val entries = zipEntries(exported.archive)

        assertEquals(
            "ZIP에는 manifest와 허용된 데이터 4개만 있다",
            listOf("manifest.json", "favorites.json", "reader_positions.json", "ui_settings.json", "api_urls.json"),
            entries.keys.toList()
        )

        val allText = entries.values.joinToString("\n") { String(it, Charsets.UTF_8) }
        assertFalse("비밀값이 ZIP 어디에도 없어야 한다", allText.contains(secret))
        assertFalse("firecrawl이라는 말 자체가 없어야 한다", allText.contains("firecrawl", ignoreCase = true))
        assertFalse(allText.contains("cookie_header"))
        assertFalse(allText.contains("previous_novel_site_origin"))
        assertFalse(allText.contains("google_oauth_token"))
        assertFalse(allText.contains("session_cookie"))

        val manifest = BackupJson.parse(entries.getValue("manifest.json").toString(Charsets.UTF_8)) as Map<*, *>
        val listed = (manifest["files"] as List<*>).map { ((it as Map<*, *>)["name"] as String) }
        assertEquals(
            listOf("favorites.json", "reader_positions.json", "ui_settings.json", "api_urls.json"),
            listed
        )

        // 덮어쓰기 복원을 해도 허용 목록 밖 키는 그대로 남고, 백업 값은 허용 키에만 반영된다.
        val result = live.engine.restore(exported.archive, RestoreMode.OVERWRITE)
        assertTrue(result is BackupRestoreResult.Success)
        assertTrue("firecrawl_api_key" in live.rawFavoritesKeys())
        assertTrue("cookie_header" in live.rawFavoritesKeys())
        assertTrue("token" in live.rawPositionsKeys())
        assertTrue("google_oauth_token" in live.rawUiKeys())
        assertEquals(secret, live.apiPrefs.getString("firecrawl_api_key", null))
        assertEquals(secret, live.apiPrefs.getString("session_cookie", null))
        assertEquals("https://old.example.com", live.apiPrefs.getString("previous_novel_site_origin", null))
        assertEquals(SAMPLE_SNAPSHOT, live.snapshot())
    }

    @Test
    fun `백업 파일에 끼어든 비밀 키는 무시하고 경고만 남긴다`() = runBlocking {
        val favoritesJson =
            """{"schemaVersion":1,"store":"favorites","favorites":[{"url":"https://sample.test/1","title":"1화","addedAt":1}],"library":[]}"""
        val positionsJson =
            """{"schemaVersion":1,"store":"reader_positions","positions":[{"key":"pos_0123456789abcdef01234567","index":2,"total":9,"updatedAt":3},{"key":"firecrawl_api_key","index":0,"total":0,"updatedAt":0}],"recent":[]}"""
        val uiJson =
            """{"schemaVersion":1,"store":"ui_settings","entries":{"theme_mode":{"type":"string","value":"DARK"},"firecrawl_api_key":{"type":"string","value":"$secret"},"future_unknown_setting":{"type":"string","value":"x"}}}"""
        val apiJson =
            """{"schemaVersion":1,"store":"api_urls","entries":{"novel_site_origin":"https://novel.example.com","previous_novel_site_origin":"https://old.example.com","firecrawl_options":"$secret"}}"""

        val files = linkedMapOf(
            BackupArchive.FAVORITES_FILE to favoritesJson.toByteArray(Charsets.UTF_8),
            BackupArchive.POSITIONS_FILE to positionsJson.toByteArray(Charsets.UTF_8),
            BackupArchive.UI_SETTINGS_FILE to uiJson.toByteArray(Charsets.UTF_8),
            BackupArchive.API_URLS_FILE to apiJson.toByteArray(Charsets.UTF_8)
        )
        val archive = archiveWith(files)

        val live = BackupTestLive()
        val inspection = live.engine.inspect(archive)
        assertTrue("허용 키만 남기고 검사 성공", inspection is BackupInspection.Valid)
        inspection as BackupInspection.Valid
        assertEquals(1, inspection.preview.favoriteCount)
        assertEquals(1, inspection.preview.readingPositionCount)
        assertEquals(1, inspection.preview.uiSettingCount)
        assertEquals(1, inspection.preview.apiUrlCount)
        assertTrue("경고가 남아야 한다", inspection.preview.warnings.size >= 3)
        assertTrue(inspection.preview.warnings.any { it.contains("허용되지 않는") })
        assertFalse("경고에 비밀값이 없어야 한다", inspection.preview.warnings.joinToString().contains(secret))

        val result = live.engine.restore(archive, RestoreMode.OVERWRITE)
        assertTrue(result is BackupRestoreResult.Success)
        result as BackupRestoreResult.Success
        assertFalse(result.warnings.joinToString().contains(secret))

        // 허용 목록 밖 키는 저장소에 생기지 않는다.
        assertFalse("firecrawl_api_key" in live.rawUiKeys())
        assertFalse("future_unknown_setting" in live.rawUiKeys())
        assertFalse(live.apiPrefs.contains("previous_novel_site_origin"))
        assertFalse(live.apiPrefs.contains("firecrawl_options"))
        assertFalse(live.rawFavoritesKeys().any { it.contains(secret) })
        assertFalse(live.rawPositionsKeys().contains("firecrawl_api_key"))
        val allValues = live.snapshot().let { snap ->
            listOf(
                snap.favorites.toString(),
                snap.positions.toString(),
                snap.uiSettings.toString(),
                snap.apiUrls.toString()
            ).joinToString()
        }
        assertFalse(allValues.contains(secret))
        assertEquals(StoredValue.Str("DARK"), live.snapshot().uiSettings["theme_mode"])
    }
}
