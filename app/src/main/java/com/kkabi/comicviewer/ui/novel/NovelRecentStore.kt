package com.kkabi.comicviewer.ui.novel

import android.content.Context
import android.content.SharedPreferences

/**
 * 최근에 연 소설 회차 목록(이어 읽기).
 *
 * core의 `NovelStore`는 저장한 작품 폴더만 들고 있어서, "최근 소설" 탭은 ui가 직접 기억한다.
 * 저장 형식(한 줄에 한 회차, 필드는 단위 구분자 `\u001F`)과 목록 규칙은 [NovelRecents]에 모아
 * 유닛 테스트로 고정한다([NovelRecentsTest]).
 */
object NovelRecents {

    const val MAX = 20

    private const val FIELD = "\u001F"
    private const val LINE = "\n"

    /** 같은 회차를 다시 열면 맨 앞으로 올리고, [MAX]개만 남긴다. */
    fun remember(list: List<NovelRecent>, entry: NovelRecent): List<NovelRecent> {
        if (entry.url.isBlank()) return list
        return (listOf(entry) + list.filterNot { it.url == entry.url }).take(MAX)
    }

    fun forget(list: List<NovelRecent>, url: String): List<NovelRecent> =
        list.filterNot { it.url == url }

    fun encode(list: List<NovelRecent>): String = list.take(MAX).joinToString(LINE) { entry ->
        listOf(
            clean(entry.title),
            clean(entry.url),
            clean(entry.seriesTitle.orEmpty()),
            entry.updatedAt.toString()
        ).joinToString(FIELD)
    }

    /** 깨진 줄은 조용히 버린다(저장 형식이 바뀌어도 앱이 죽지 않게). */
    fun decode(raw: String): List<NovelRecent> {
        if (raw.isBlank()) return emptyList()
        return raw.lineSequence()
            .mapNotNull { line ->
                val parts = line.split(FIELD)
                if (parts.size < 2) return@mapNotNull null
                val url = parts[1].trim()
                if (url.isEmpty()) return@mapNotNull null
                NovelRecent(
                    title = parts[0].trim(),
                    url = url,
                    seriesTitle = parts.getOrNull(2)?.trim()?.ifBlank { null },
                    updatedAt = parts.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L
                )
            }
            .take(MAX)
            .toList()
    }

    private fun clean(value: String): String =
        value.replace(FIELD, " ").replace("\r", " ").replace("\n", " ")
}

/** 최근 소설 목록을 SharedPreferences 한 칸에 담는다. */
class NovelRecentStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    fun load(): List<NovelRecent> = NovelRecents.decode(prefs.getString(KEY_RECENT, "").orEmpty())

    fun save(list: List<NovelRecent>) {
        prefs.edit().putString(KEY_RECENT, NovelRecents.encode(list)).apply()
    }

    companion object {
        /** 앱 안의 다른 저장소(ui_settings·reader_positions·kkabi_reader)와 파일을 따로 둔다. */
        const val PREF_NAME = "novel_reader"

        private const val KEY_RECENT = "recent_novels"
    }
}
