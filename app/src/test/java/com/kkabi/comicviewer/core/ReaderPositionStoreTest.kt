package com.kkabi.comicviewer.core

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 최근 기록 비우기 검증.
 *
 * 보관함 비우기가 \"보관함 + 최근 기록\"만 비우고 **이어보기 위치는 남기는지**를
 * [FakePreferencesDataStore]로 확인한다. 위치는 `pos_*` 키에 문자열 하나로 저장되므로 `org.json`을 타지 않는다.
 */
class ReaderPositionStoreTest {

    private val data = FakePreferencesDataStore()
    private val store = ReaderPositionStore.forTest(data)

    private val recentJson =
        """[{"url":"https://comic.test/7","title":"7화","index":12,"total":30,"updatedAt":5}]"""

    private suspend fun seedRecent() {
        data.edit { prefs -> prefs[ReaderPositionStore.RECENT_KEY] = recentJson }
    }

    private suspend fun rawRecent(): String? = data.data.first()[ReaderPositionStore.RECENT_KEY]

    @Test
    fun `최근 기록을 비우면 영속 저장소에서 최근 기록이 사라진다`() = runBlocking {
        seedRecent()

        store.clearRecent()

        assertNull(rawRecent())
        assertTrue(store.recent().isEmpty())
    }

    @Test
    fun `최근 기록을 비워도 이어보기 위치는 남는다`() = runBlocking {
        val url = "https://comic.test/7"
        store.save(url, index = 12, total = 30)
        seedRecent()

        store.clearRecent()

        val position = store.load(url)
        assertEquals("이어보기 위치는 그대로여야 해요", 12, position?.index)
        assertEquals(30, position?.total)
    }

    @Test
    fun `이미 비어 있는 최근 기록을 또 비워도 안전하다`() = runBlocking {
        store.clearRecent()
        store.clearRecent()

        assertNull(rawRecent())
        assertTrue(store.recent().isEmpty())
    }

    @Test
    fun `위치만 지우면 최근 기록은 그대로다`() = runBlocking {
        val url = "https://comic.test/7"
        store.save(url, index = 3, total = 9)
        seedRecent()

        store.clear(url)

        assertNull(store.load(url))
        assertEquals("최근 기록은 건드리지 않아요", recentJson, rawRecent())
    }
}
