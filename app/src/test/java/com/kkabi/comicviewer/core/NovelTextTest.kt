package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소설 본문 합치기 규칙([NovelText]) 검증.
 *
 * `.txt` 기기 저장(`NovelStore.seriesText`)과 공유 내보내기가 **같은 형식**을 쓰도록 모아 둔 곳이라,
 * 형식을 여기서 고정한다.
 */
class NovelTextTest {

    private fun chapter(title: String, vararg paragraphs: String) = NovelChapter(
        title = title,
        url = "https://novelpia.com/novel/123/$title",
        paragraphs = paragraphs.toList()
    )

    @Test
    fun `작품명과 회차 제목 문단을 순서대로 이어 붙인다`() {
        val text = NovelText.build(
            "검은 바다",
            listOf(chapter("1화", "첫 문단", "둘째 문단"), chapter("2화", "다음 화"))
        )

        assertEquals(
            "검은 바다\r\n\r\n" +
                "--- 1화 ---\r\n\r\n첫 문단\r\n\r\n둘째 문단\r\n\r\n" +
                "--- 2화 ---\r\n\r\n다음 화\r\n",
            text
        )
    }

    @Test
    fun `작품명 줄을 빼고 만들 수 있다`() {
        val text = NovelText.build("검은 바다", listOf(chapter("1화", "본문")), includeTitle = false)

        assertTrue(text.startsWith("--- 1화 ---\r\n\r\n"))
        assertTrue(!text.contains("검은 바다"))
    }

    @Test
    fun `제목이 빈 화는 기본 제목을 쓴다`() {
        val text = NovelText.build("작품", listOf(chapter("   ", "본문")))

        assertTrue(text.contains("--- ${NovelText.UNTITLED_CHAPTER} ---"))
    }

    @Test
    fun `화가 없으면 빈 문자열이다`() {
        assertEquals("", NovelText.build("작품", emptyList()))
    }
}
