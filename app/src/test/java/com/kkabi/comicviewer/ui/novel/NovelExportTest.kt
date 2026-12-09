package com.kkabi.comicviewer.ui.novel

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** `.txt` 내보내기 파일 이름·글자 수 계산 검증. */
class NovelExportTest {

    @Test
    fun `작품명과 화 수로 기본 이름을 만든다`() {
        assertEquals("원피스 12화.txt", NovelExport.fileName("원피스", 12, fallback = "https://x.test"))
        // 화 수를 모르면(0) 이름만 쓴다.
        assertEquals("원피스.txt", NovelExport.fileName("원피스", 0, fallback = "https://x.test"))
    }

    @Test
    fun `작품명이 없으면 대신 쓸 이름을 쓴다`() {
        assertEquals("example 3화.txt", NovelExport.fileName(null, 3, fallback = "example"))
        assertEquals("novel 3화.txt", NovelExport.fileName("   ", 3, fallback = ""))
    }

    @Test
    fun `파일 이름에 쓸 수 없는 문자를 지운다`() {
        assertEquals("a b c", NovelExport.sanitize("a/b:c*?\"<>|"))
        assertEquals("앞 뒤", NovelExport.sanitize("  앞\u0000뒤  "))
        // 끝의 점은 윈도·SAF가 싫어한다.
        assertEquals("제목", NovelExport.sanitize("제목..."))
    }

    @Test
    fun `이름이 너무 길면 잘라 낸다`() {
        val name = NovelExport.fileName("가".repeat(200), 5, fallback = "x")
        assertTrue(name.length <= NovelExport.MAX_NAME_LENGTH)
        assertTrue(name.endsWith(NovelExport.EXTENSION))
    }

    @Test
    fun `본문이 비면 내보낼 것이 없다`() {
        val empty = NovelExport.plan("작품.txt", "   \n", 3)
        assertTrue(empty.isEmpty)
        assertFalse(NovelExport.plan("작품.txt", "본문", 3).isEmpty)
    }

    @Test
    fun `글자 수는 끝의 빈 줄을 세지 않는다`() {
        val plan = NovelExport.plan("작품.txt", "가나다\n\n", 1)
        assertEquals(3, plan.charCount)
    }

    @Test
    fun `계획의 이름도 한 번 더 다듬는다`() {
        val plan = NovelExport.plan("작품/이름", "본문", 2)
        assertEquals("작품 이름.txt", plan.fileName)
        assertEquals(2, plan.chapterCount)
    }

    @Test
    fun `글자 수는 세 자리마다 쉼표를 넣는다`() {
        assertEquals("0", NovelExport.charCountText(0))
        assertEquals("999", NovelExport.charCountText(999))
        assertEquals("1,000", NovelExport.charCountText(1_000))
        assertEquals("12,345", NovelExport.charCountText(12_345))
    }
}
