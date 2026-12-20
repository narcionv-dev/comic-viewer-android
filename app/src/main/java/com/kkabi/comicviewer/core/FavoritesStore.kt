package com.kkabi.comicviewer.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException

// 앱 전체에서 하나만 쓰는 DataStore. 이어보기(reader_positions)와 파일을 따로 둔다.
// P0-1 백업(core/backup)도 같은 DataStore 인스턴스를 읽고 쓴다(같은 파일에 두 번째 DataStore를 만들면 안 됨).
internal val Context.favoritePreferences: DataStore<Preferences> by preferencesDataStore(name = "comic_favorites")

/**
 * 즐겨찾기와 보관함(완독 표시)을 저장한다.
 *
 * - **즐겨찾기**: 작품 주소, 제목, 담은 시각. 작품 하나가 한 항목이다.
 * - **보관함**: 읽던 작품 목록에 마지막으로 읽은 시각([LibraryEntry.lastReadAt])과 완독 여부([LibraryEntry.finished])를 붙인다.
 *
 * 둘 다 DataStore에 JSON 문자열 하나로 저장하므로 앱을 껐다 켜도 남는다.
 * 같은 작품 주소를 다시 담으면 중복으로 쌓이지 않고, 즐겨찾기는 처음 담은 시각과 순서를 유지한다.
 *
 * ui에서는 `val favorites = FavoritesStore(context)`처럼 하나 만들어 쓰고,
 * 목록 화면은 [favoritesFlow]·[libraryFlow]를 구독하면 바뀔 때마다 자동으로 갱신된다.
 */
class FavoritesStore private constructor(private val dataStore: DataStore<Preferences>) {

    /** 앱에서 쓰는 기본 생성자. `comic_favorites` DataStore 하나를 함께 쓴다. */
    constructor(context: Context) : this(context.favoritePreferences)

    /** 즐겨찾기 한 항목. [addedAt]은 처음 담은 시각(밀리초). */
    data class Favorite(
        val url: String,
        val title: String,
        val addedAt: Long
    )

    /** 보관함 한 항목. [finished]가 true면 완독한 작품이다. */
    data class LibraryEntry(
        val url: String,
        val title: String,
        val addedAt: Long,
        val lastReadAt: Long = 0L,
        val finished: Boolean = false
    )

    // 저장 파일이 깨져도 앱이 죽지 않도록 읽기 오류는 빈 값으로 넘긴다.
    private val preferences: Flow<Preferences> = dataStore.data
        .catch { error -> if (error is IOException) emit(emptyPreferences()) else throw error }

    /** 즐겨찾기 목록(최근에 담은 것부터). 화면에서 구독한다. */
    val favoritesFlow: Flow<List<Favorite>> = preferences.map { parseFavorites(it[FAVORITES_KEY]) }

    /** 보관함 목록(최근에 읽은 것부터). 화면에서 구독한다. */
    val libraryFlow: Flow<List<LibraryEntry>> = preferences.map { parseLibrary(it[LIBRARY_KEY]) }

    // ---------------------------------------------------------------- 즐겨찾기

    /** 즐겨찾기 목록을 한 번 읽는다. */
    suspend fun favorites(): List<Favorite> = favoritesFlow.first()

    /** 즐겨찾기 하나를 읽는다. 없으면 null. */
    suspend fun favorite(url: String): Favorite? {
        val key = keyOf(url) ?: return null
        return favorites().firstOrNull { it.url == key }
    }

    suspend fun isFavorite(url: String): Boolean = favorite(url) != null

    /**
     * 즐겨찾기에 담는다. 이미 담긴 작품이면 제목만 새 값으로 고치고 담은 시각·순서는 그대로 둔다.
     * [title]이 비어 있으면 주소를 제목으로 쓴다.
     */
    suspend fun addFavorite(url: String, title: String = ""): Favorite {
        val key = requireUrl(url)
        var saved = newFavorite(key, title)
        dataStore.edit { prefs ->
            val current = parseFavorites(prefs[FAVORITES_KEY])
            val existing = current.firstOrNull { it.url == key }
            val entry = when {
                existing == null -> newFavorite(key, title)
                title.isBlank() -> existing
                else -> existing.copy(title = title.trim())
            }
            saved = entry
            prefs[FAVORITES_KEY] = favoritesToJson(
                putFirst(current, entry, FAVORITE_LIMIT) { it.url == key }
            )
        }
        return saved
    }

    /** 즐겨찾기에서 뺀다. 실제로 뺐으면 true. */
    suspend fun removeFavorite(url: String): Boolean {
        val key = keyOf(url) ?: return false
        var removed = false
        dataStore.edit { prefs ->
            val current = parseFavorites(prefs[FAVORITES_KEY])
            val next = current.filterNot { it.url == key }
            removed = next.size != current.size
            if (removed) prefs[FAVORITES_KEY] = favoritesToJson(next)
        }
        return removed
    }

    /**
     * 즐겨찾기를 켜고 끈다. 돌아오는 값이 **지금 상태**다.
     * true면 방금 담았다는 뜻이고, false면 방금 뺐다는 뜻이다.
     */
    suspend fun toggleFavorite(url: String, title: String = ""): Boolean {
        val key = requireUrl(url)
        var favorite = false
        dataStore.edit { prefs ->
            val current = parseFavorites(prefs[FAVORITES_KEY])
            favorite = current.none { it.url == key }
            val next = if (favorite) {
                putFirst(current, newFavorite(key, title), FAVORITE_LIMIT) { it.url == key }
            } else {
                current.filterNot { it.url == key }
            }
            prefs[FAVORITES_KEY] = favoritesToJson(next)
        }
        return favorite
    }

    /** 담긴 작품의 제목만 바꾼다(사이트 제목이 바뀌었을 때). 없으면 false. */
    suspend fun renameFavorite(url: String, title: String): Boolean {
        val key = keyOf(url) ?: return false
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return false
        var renamed = false
        dataStore.edit { prefs ->
            val current = parseFavorites(prefs[FAVORITES_KEY])
            renamed = current.any { it.url == key }
            if (renamed) {
                prefs[FAVORITES_KEY] = favoritesToJson(
                    current.map { if (it.url == key) it.copy(title = trimmed) else it }
                )
            }
        }
        return renamed
    }

    /** 즐겨찾기를 모두 비운다. */
    suspend fun clearFavorites() {
        dataStore.edit { prefs -> prefs.remove(FAVORITES_KEY) }
    }

    // ---------------------------------------------------------------- 보관함

    /**
     * 보관함 목록을 한 번 읽는다. [finished]가 null이면 전체, true면 완독한 것만, false면 읽는 중인 것만.
     */
    suspend fun library(finished: Boolean? = null): List<LibraryEntry> {
        val all = libraryFlow.first()
        if (finished == null) return all
        return all.filter { it.finished == finished }
    }

    /** 보관함 한 항목을 읽는다. 없으면 null. */
    suspend fun libraryEntry(url: String): LibraryEntry? {
        val key = keyOf(url) ?: return null
        return library().firstOrNull { it.url == key }
    }

    /**
     * 보관함에 담는다. 이미 있으면 제목만 보완하고 완독 여부·마지막으로 읽은 시각은 건드리지 않는다.
     * [finished]는 새로 담을 때만 쓰인다(이미 완독한 작품이 실수로 "읽는 중"으로 돌아가지 않게).
     */
    suspend fun saveToLibrary(url: String, title: String = "", finished: Boolean = false): LibraryEntry {
        val key = requireUrl(url)
        var saved = newLibraryEntry(key, title, finished)
        dataStore.edit { prefs ->
            val current = parseLibrary(prefs[LIBRARY_KEY])
            val existing = current.firstOrNull { it.url == key }
            val entry = existing?.let { old ->
                if (title.isBlank()) old else old.copy(title = title.trim())
            } ?: newLibraryEntry(key, title, finished)
            saved = entry
            prefs[LIBRARY_KEY] = libraryToJson(
                putFirst(current, entry, LIBRARY_LIMIT) { it.url == key }
            )
        }
        return saved
    }

    /**
     * 읽기 시작/이어보기 기록. 보관함에 없으면 담고, 있으면 [lastReadAt]만 지금으로 올린다.
     * 목록 맨 앞으로 올라온다.
     */
    suspend fun touchLibrary(url: String, title: String = ""): LibraryEntry {
        val key = requireUrl(url)
        val now = System.currentTimeMillis()
        var saved = newLibraryEntry(key, title, finished = false)
        dataStore.edit { prefs ->
            val current = parseLibrary(prefs[LIBRARY_KEY])
            val existing = current.firstOrNull { it.url == key }
            val entry = if (existing == null) {
                newLibraryEntry(key, title, finished = false, lastReadAt = now)
            } else {
                existing.copy(title = title.ifBlank { existing.title }, lastReadAt = now)
            }
            saved = entry
            prefs[LIBRARY_KEY] = libraryToJson(
                putFirst(current, entry, LIBRARY_LIMIT) { it.url == key }
            )
        }
        return saved
    }

    /**
     * 완독 여부를 정한다. 보관함에 없는 작품이면 새로 담는다(웹 미니앱처럼 끝까지 읽으면 자동으로 담기는 흐름).
     * 저장한 항목을 돌려준다.
     */
    suspend fun setFinished(url: String, finished: Boolean, title: String = ""): LibraryEntry {
        val key = requireUrl(url)
        var saved = newLibraryEntry(key, title, finished = finished)
        dataStore.edit { prefs ->
            val current = parseLibrary(prefs[LIBRARY_KEY])
            val existing = current.firstOrNull { it.url == key }
            val entry = existing?.let { old ->
                old.copy(finished = finished, title = title.ifBlank { old.title })
            } ?: newLibraryEntry(key, title, finished = finished)
            saved = entry
            prefs[LIBRARY_KEY] = libraryToJson(
                putFirst(current, entry, LIBRARY_LIMIT) { it.url == key }
            )
        }
        return saved
    }

    /** 완독으로 표시한다([setFinished]의 짧은 형태). */
    suspend fun markFinished(url: String, title: String = ""): LibraryEntry =
        setFinished(url, finished = true, title = title)

    /** 완독 표시를 켜고 끈다. 돌아오는 값이 **지금 상태**(true = 완독)다. */
    suspend fun toggleFinished(url: String, title: String = ""): Boolean {
        val key = requireUrl(url)
        var finished = false
        dataStore.edit { prefs ->
            val current = parseLibrary(prefs[LIBRARY_KEY])
            val existing = current.firstOrNull { it.url == key }
            finished = existing?.finished != true
            val entry = existing?.copy(finished = finished)
                ?: newLibraryEntry(key, title, finished = finished)
            prefs[LIBRARY_KEY] = libraryToJson(
                putFirst(current, entry, LIBRARY_LIMIT) { it.url == key }
            )
        }
        return finished
    }

    suspend fun isFinished(url: String): Boolean {
        val key = keyOf(url) ?: return false
        return library().firstOrNull { it.url == key }?.finished == true
    }

    /** 보관함에서 뺀다. 실제로 뺐으면 true. */
    suspend fun removeFromLibrary(url: String): Boolean {
        val key = keyOf(url) ?: return false
        var removed = false
        dataStore.edit { prefs ->
            val current = parseLibrary(prefs[LIBRARY_KEY])
            val next = current.filterNot { it.url == key }
            removed = next.size != current.size
            if (removed) prefs[LIBRARY_KEY] = libraryToJson(next)
        }
        return removed
    }

    /**
     * 보관함을 모두 비운다. **즐겨찾기와 오프라인 저장 화 파일은 그대로 둔다.**
     *
     * 영속 저장소(DataStore의 `library_json`)에서 보관함 키를 지우므로 앱을 꺼도 비운 상태가 남는다.
     * 이미 비어 있어도 안전하다. 화면의 "보관함 비우기"는 이 메서드 하나만 부르면 되고,
     * 최근 기록(`ReaderPositionStore`)까지 함께 비우려면 [ReaderPositionStore.clearRecent]를 잔에 부른다.
     */
    suspend fun clearLibrary() {
        dataStore.edit { prefs -> prefs.remove(LIBRARY_KEY) }
    }

    // ---------------------------------------------------------------- 공통

    /** 즐겨찾기와 보관함 양쪽에서 이 작품을 지운다. 작품을 통째로 지울 때 ui가 부른다. */
    suspend fun removeEverywhere(url: String) {
        removeFavorite(url)
        removeFromLibrary(url)
    }

    /** 저장된 즐겨찾기·보관함을 모두 지운다. */
    suspend fun clearAll() {
        dataStore.edit { prefs ->
            prefs.remove(FAVORITES_KEY)
            prefs.remove(LIBRARY_KEY)
        }
    }

    private fun keyOf(url: String): String? = url.trim().ifEmpty { null }

    private fun requireUrl(url: String): String {
        val trimmed = url.trim()
        require(trimmed.isNotEmpty()) { "작품 주소가 비어 있어요." }
        return trimmed
    }

    private fun newFavorite(url: String, title: String): Favorite =
        Favorite(url = url, title = title.trim().ifBlank { url }, addedAt = System.currentTimeMillis())

    private fun newLibraryEntry(
        url: String,
        title: String,
        finished: Boolean,
        lastReadAt: Long = 0L
    ): LibraryEntry = LibraryEntry(
        url = url,
        title = title.trim().ifBlank { url },
        addedAt = System.currentTimeMillis(),
        lastReadAt = lastReadAt,
        finished = finished
    )

    /** [entry]를 맨 앞에 두고 [same]에 해당하는 옛 항목은 뺀 목록. [limit]을 넘으면 오래된 것부터 버린다. */
    private fun <T> putFirst(
        current: List<T>,
        entry: T,
        limit: Int,
        same: (T) -> Boolean
    ): List<T> {
        val next = ArrayList<T>(current.size + 1)
        next.add(entry)
        for (item in current) if (!same(item)) next.add(item)
        while (next.size > limit) next.removeAt(next.size - 1)
        return next
    }

    // ---------------------------------------------------------------- JSON

    private fun parseFavorites(raw: String?): List<Favorite> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isBlank()) continue
                    add(
                        Favorite(
                            url = url,
                            title = obj.optString("title").ifBlank { url },
                            addedAt = obj.optLong("addedAt")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun favoritesToJson(list: List<Favorite>): String {
        val array = JSONArray()
        for (item in list) {
            array.put(
                JSONObject()
                    .put("url", item.url)
                    .put("title", item.title)
                    .put("addedAt", item.addedAt)
            )
        }
        return array.toString()
    }

    private fun parseLibrary(raw: String?): List<LibraryEntry> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isBlank()) continue
                    add(
                        LibraryEntry(
                            url = url,
                            title = obj.optString("title").ifBlank { url },
                            addedAt = obj.optLong("addedAt"),
                            lastReadAt = obj.optLong("lastReadAt"),
                            finished = obj.optBoolean("finished")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun libraryToJson(list: List<LibraryEntry>): String {
        val array = JSONArray()
        for (item in list) {
            array.put(
                JSONObject()
                    .put("url", item.url)
                    .put("title", item.title)
                    .put("addedAt", item.addedAt)
                    .put("lastReadAt", item.lastReadAt)
                    .put("finished", item.finished)
            )
        }
        return array.toString()
    }

    companion object {
        /** 즐겨찾기 최대 개수. 넘으면 오래된 것부터 버린다. */
        const val FAVORITE_LIMIT = 200

        /** 보관함 최대 개수. */
        const val LIBRARY_LIMIT = 200

        /** 단위 테스트용 생성. 앱에서는 Context를 받는 생성자를 쓴다. */
        internal fun forTest(dataStore: DataStore<Preferences>): FavoritesStore =
            FavoritesStore(dataStore)

        internal val FAVORITES_KEY = stringPreferencesKey("favorites_json")
        internal val LIBRARY_KEY = stringPreferencesKey("library_json")
    }
}
