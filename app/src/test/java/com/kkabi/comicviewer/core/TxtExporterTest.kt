package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `.txt` 내보내기 형식 검증. 안드로이드 저장 대화상자(SAF)를 타지 않는 부분만 본다.
 */
class TxtExporterTest {

    @Test
    fun `파일 이름은 작품명과 화 수로 만든다`() {
        assertEquals("검은 바다 (12화).txt", TxtExporter.suggestFileName("검은 바다", 12))
        assertEquals("검은 바다 (1화).txt", TxtExporter.suggestFileName("검은 바다", 1))
    }

    @Test
    fun `작품명이 없으면 기본 이름을 쓴다`() {
        assertEquals("웹소설 (3화).txt", TxtExporter.suggestFileName(null, 3))
        assertEquals("웹소설 (3화).txt", TxtExporter.suggestFileName("   ", 3))
    }

    @Test
    fun `화 수가 없으면 괄호를 붙이지 않는다`() {
        assertEquals("검은 바다.txt", TxtExporter.suggestFileName("검은 바다", 0))
    }

    @Test
    fun `파일 이름에 쓸 수 없는 글자를 바꾼다`() {
        assertEquals("원피스_ 1부_ 최종 (5화).txt", TxtExporter.suggestFileName("원피스: 1부? 최종", 5))
        assertEquals("a_b_c_d_e (2화).txt", TxtExporter.suggestFileName("a/b\\c*d|e", 2))
        // 앞뒤 점과 공백은 뺀다(윈도우에서 숨김 파일이 되지 않게).
        assertEquals("제목 (1화).txt", TxtExporter.suggestFileName("  ..제목..  ", 1))
    }

    @Test
    fun `긴 작품명은 이름 길이 제한 안으로 줄인다`() {
        val name = TxtExporter.suggestFileName("가".repeat(200), 10)
        assertTrue("이름이 너무 길어요: ${name.length}", name.length <= 60 + " (10화).txt".length)
        assertTrue(name.endsWith(" (10화).txt"))
    }

    @Test
    fun `줄바꿈은 모두 CRLF로 맞춘다`() {
        assertEquals("가\r\n나\r\n다", TxtExporter.normalizeNewlines("가\n나\r\n다"))
        assertEquals("가\r\n나", TxtExporter.normalizeNewlines("가\r나"))
        assertEquals("가\r\n\r\n나", TxtExporter.normalizeNewlines("가\n\n나"))
        // 이미 CRLF면 그대로.
        assertEquals("가\r\n나", TxtExporter.normalizeNewlines("가\r\n나"))
    }

    @Test
    fun `BOM 없이 UTF-8로 쓴다`() {
        val bytes = TxtExporter.prepareBytes("검은 바다\r\n본문")

        assertFalse(
            "BOM으로 시작하면 안 돼요: ${bytes.take(3)}",
            bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()
        )
        assertEquals("검은 바다\r\n본문", String(bytes, Charsets.UTF_8))
        // 한글은 UTF-8 3바이트다.
        assertEquals("검".toByteArray(Charsets.UTF_8).size * 3, bytes.copyOfRange(0, 9).size)
    }

    @Test
    fun `본문에 섞인 LF도 CRLF로 바꿔 쓴다`() {
        val bytes = TxtExporter.prepareBytes("첫 줄\n둘째 줄")
        assertEquals("첫 줄\r\n둘째 줄", String(bytes, Charsets.UTF_8))
        assertTrue(String(bytes, Charsets.UTF_8).contains("\r\n"))
    }

    @Test
    fun `MIME 형식은 text plain이다`() {
        assertEquals("text/plain", TxtExporter.MIME_TYPE)
    }
}
