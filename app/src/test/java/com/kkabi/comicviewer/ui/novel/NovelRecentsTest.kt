package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 최근 소설 목록의 저장 형식·순서 규칙 검증. */
class NovelRecentsTest {

    private fun entry(title: String, url: String, series: String? = "작품", at: Long = 0L) =
        NovelRecent(title = title, url = url, seriesTitle = series, updatedAt = at)

    @Test
    fun `저장했다가 읽으면 그대로 돌아온다`() {
        val list = listOf(
            entry("12화", "https://a.test/12", at = 1_000L),
            entry("13화", "https://a.test/13", series = null, at = 2_000L)
        )
        val restored = NovelRecents.decode(NovelRecents.encode(list))
        assertEquals(2, restored.size)
        assertEquals("12화", restored[0].title)
        assertEquals("https://a.test/12", restored[0].url)
        assertEquals(1_000L, restored[0].updatedAt)
        assertEquals("13화", restored[1].title)
        assertEquals(null, restored[1].seriesTitle)
    }

    @Test
    fun `같은 회차를 다시 열면 맨 앞으로 온다`() {
        val list = listOf(entry("12화", "u12"), entry("13화", "u13"))
        val next = NovelRecents.remember(list, entry("13화", "u13"))
        assertEquals("u13", next.first().url)
        assertEquals(2, next.size)
    }

    @Test
    fun `목록은 최대 스무 개까지만 남는다`() {
        var list = emptyList<NovelRecent>()
        repeat(30) { index ->
            list = NovelRecents.remember(list, entry("${index}화", "u$index"))
        }
        assertEquals(NovelRecents.MAX, list.size)
        assertEquals("u29", list.first().url)
    }

    @Test
    fun `빈 주소는 넣지 않고 지우기는 그 회차만 뺀다`() {
        val list = listOf(entry("12화", "u12"))
        assertEquals(list, NovelRecents.remember(list, entry("", "")))
        assertTrue(NovelRecents.forget(list, "u12").isEmpty())
        assertEquals(list, NovelRecents.forget(list, "u99"))
    }

    @Test
    fun `깨진 줄은 건너뛴다`() {
        assertEquals(emptyList<NovelRecent>(), NovelRecents.decode(""))
        assertEquals(emptyList<NovelRecent>(), NovelRecents.decode("제목만 있음"))
        val restored = NovelRecents.decode("제목\u001F\u001F작품\u001F0")
        assertEquals(emptyList<NovelRecent>(), restored)
    }

    @Test
    fun `필드 안의 구분자·줄바꿈은 공백으로 바꿔 저장한다`() {
        val messy = NovelRecent(title = "1\u001F2\n3", url = "u1", seriesTitle = "작\n품")
        val restored = NovelRecents.decode(NovelRecents.encode(listOf(messy)))
        assertEquals(1, restored.size)
        assertEquals("u1", restored[0].url)
        assertEquals("1 2 3", restored[0].title)
        assertEquals("작 품", restored[0].seriesTitle)
    }
}
