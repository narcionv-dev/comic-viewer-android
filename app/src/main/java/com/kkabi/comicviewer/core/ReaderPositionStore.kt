package com.kkabi.comicviewer.core

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.first
import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

// 앱 전체에서 하나만 쓰는 DataStore. 파일명은 reader_positions.preferences_pb.
// P0-1 백업(core/backup)도 같은 DataStore 인스턴스를 읽고 쓴다(같은 파일에 두 번째 DataStore를 만들면 안 됨).
internal val Context.readerPositions: DataStore<Preferences> by preferencesDataStore(name = "reader_positions")

/**
 * 화(챕터)별 이어보기 위치를 저장하고 복원한다.
 *
 * - 위치: `pos_<url해시>` 키에 "인덱스|전체장수|저장시각" 문자열로 저장한다.
 * - 최근 기록: `recent_json` 키에 최근에 본 화가 목록으로 쌓인다(최대 [RECENT_LIMIT]개).
 *
 * DataStore는 앱을 지우기 전까지 남으므로 앱을 껐다 켜도 이어보기가 유지된다.
 */
class ReaderPositionStore private constructor(private val dataStore: DataStore<Preferences>) {

    /** 앱에서 쓰는 기본 생성자. `reader_positions` DataStore 하나를 함께 쓴다. */
    constructor(context: Context) : this(context.readerPositions)

    data class Position(val index: Int, val total: Int, val updatedAt: Long)

    data class RecentChapter(
        val url: String,
        val title: String,
        val index: Int,
        val total: Int,
        val updatedAt: Long
    )

    /** 읽던 위치를 저장한다. [index]는 화면 맨 위에 보이는 이미지 번호(0부터). */
    suspend fun save(chapterUrl: String, index: Int, total: Int) {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            prefs[positionKey(chapterUrl)] = "$index|$total|$now"
        }
    }

    suspend fun load(chapterUrl: String): Position? {
        val raw = dataStore.data.first()[positionKey(chapterUrl)] ?: return null
        val parts = raw.split("|")
        if (parts.size < 3) return null
        val index = parts[0].toIntOrNull() ?: return null
        val total = parts[1].toIntOrNull() ?: 0
        val updatedAt = parts[2].toLongOrNull() ?: 0L
        return Position(index.coerceAtLeast(0), total, updatedAt)
    }

    /** 최근 기록 목록에 이 화를 맨 앞으로 올린다. 같은 화는 중복해서 쌓지 않는다. */
    suspend fun remember(chapterUrl: String, title: String, index: Int, total: Int) {
        val now = System.currentTimeMillis()
        dataStore.edit { prefs ->
            val list = parseRecent(prefs[RECENT_KEY])
                .filterNot { it.url == chapterUrl }
                .toMutableList()
            list.add(
                0,
                RecentChapter(
                    url = chapterUrl,
                    title = title.ifBlank { chapterUrl },
                    index = index,
                    total = total,
                    updatedAt = now
                )
            )
            while (list.size > RECENT_LIMIT) list.removeAt(list.size - 1)
            prefs[RECENT_KEY] = toJson(list)
        }
    }

    suspend fun recent(limit: Int = RECENT_LIMIT): List<RecentChapter> {
        val raw = dataStore.data.first()[RECENT_KEY] ?: return emptyList()
        return parseRecent(raw).take(limit)
    }

    /** 이 화의 위치와 최근 기록을 지운다. */
    suspend fun forget(chapterUrl: String) {
        dataStore.edit { prefs ->
            prefs.remove(positionKey(chapterUrl))
            val list = parseRecent(prefs[RECENT_KEY]).filterNot { it.url == chapterUrl }
            prefs[RECENT_KEY] = toJson(list)
        }
    }

    /** 즐겨찾기처럼 화 목록과 무관하게 위치만 지울 때. */
    suspend fun clear(chapterUrl: String) {
        dataStore.edit { prefs -> prefs.remove(positionKey(chapterUrl)) }
    }

    /**
     * 최근 기록을 모두 비운다. **이어보기 위치(`pos_*`)는 그대로 둔다.**
     *
     * 보관함 비우기에서 [FavoritesStore.clearLibrary]와 잔에 부르는 메서드다. 목록만 비워도
     * 다시 그 화를 열면 이어보기 위치로 돌아간다. 영속 저장소에서 `recent_json` 키를 지우므로
     * 앱을 꺼도 빈 상태가 남는다. 이미 비어 있어도 안전하다.
     */
    suspend fun clearRecent() {
        dataStore.edit { prefs -> prefs.remove(RECENT_KEY) }
    }

    private fun positionKey(chapterUrl: String) =
        stringPreferencesKey("pos_" + sha1(chapterUrl))

    private fun sha1(text: String): String {
        val digest = MessageDigest.getInstance("SHA-1").digest(text.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }.take(24)
    }

    private fun parseRecent(raw: String?): List<RecentChapter> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val url = obj.optString("url")
                    if (url.isBlank()) continue
                    add(
                        RecentChapter(
                            url = url,
                            title = obj.optString("title"),
                            index = obj.optInt("index"),
                            total = obj.optInt("total"),
                            updatedAt = obj.optLong("updatedAt")
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun toJson(list: List<RecentChapter>): String {
        val array = JSONArray()
        for (item in list) {
            array.put(
                JSONObject()
                    .put("url", item.url)
                    .put("title", item.title)
                    .put("index", item.index)
                    .put("total", item.total)
                    .put("updatedAt", item.updatedAt)
            )
        }
        return array.toString()
    }

    companion object {
        const val RECENT_LIMIT = 30

        /** 단위 테스트용 생성. 앱에서는 Context를 받는 생성자를 쓴다. */
        internal fun forTest(dataStore: DataStore<Preferences>): ReaderPositionStore =
            ReaderPositionStore(dataStore)

        internal val RECENT_KEY = stringPreferencesKey("recent_json")
    }
}
