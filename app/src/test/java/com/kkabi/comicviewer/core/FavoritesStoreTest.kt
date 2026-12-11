package com.kkabi.comicviewer.core

import androidx.datastore.preferences.core.edit
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 보관함 비우기 검증.
 *
 * 안드로이드 `Context` 대신 [FakePreferencesDataStore]를 넣어, **영속 저장소에서 실제로 지워지는지**와
 * **즐겨찾기는 그대로 남는지**를 본다. 저장 형식(JSON)을 직접 넣고 빼므로 `org.json`을 타지 않는다
 * (`testDebugUnitTest`에서 안드로이드 `org.json`은 껍데기이기 때문이다).
 */
class FavoritesStoreTest {

    private val data = FakePreferencesDataStore()
    private val store = FavoritesStore.forTest(data)

    private val libraryJson =
        """[{"url":"https://comic.test/1","title":"1화","addedAt":1,"lastReadAt":5,"finished":false}]"""
    private val favoritesJson =
        """[{"url":"https://comic.test/1","title":"1화","addedAt":1}]"""

    /** 보관함·즐겨찾기에 각각 한 항목이 저장된 상태를 만든다. */
    private suspend fun seed() {
        data.edit { prefs ->
            prefs[FavoritesStore.LIBRARY_KEY] = libraryJson
            prefs[FavoritesStore.FAVORITES_KEY] = favoritesJson
        }
    }

    private suspend fun rawLibrary(): String? = data.data.first()[FavoritesStore.LIBRARY_KEY]

    private suspend fun rawFavorites(): String? = data.data.first()[FavoritesStore.FAVORITES_KEY]

    @Test
    fun `보관함을 비우면 영속 저장소에서 보관함이 사라진다`() = runBlocking {
        seed()
        assertNotNull(rawLibrary())

        store.clearLibrary()

        assertNull("보관함 키가 저장소에 남으면 안 돼요", rawLibrary())
        assertTrue("비운 뒤 목록은 비어 있어야 해요", store.library().isEmpty())
    }

    @Test
    fun `보관함을 비워도 즐겨찾기는 그대로 남는다`() = runBlocking {
        seed()

        store.clearLibrary()

        assertEquals("즐겨찾기는 보관함 비우기와 무관해요", favoritesJson, rawFavorites())
    }

    @Test
    fun `이미 비어 있는 보관함을 또 비워도 안전하다`() = runBlocking {
        seed()
        store.clearLibrary()

        store.clearLibrary()

        assertNull(rawLibrary())
        assertTrue(store.library().isEmpty())
        assertEquals(favoritesJson, rawFavorites())
    }

    @Test
    fun `모두 지우면 즐겨찾기와 보관함이 함께 사라진다`() = runBlocking {
        seed()

        store.clearAll()

        assertNull(rawLibrary())
        assertNull(rawFavorites())
    }
}
