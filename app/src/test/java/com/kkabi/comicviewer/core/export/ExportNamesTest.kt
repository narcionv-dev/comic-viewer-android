package com.kkabi.comicviewer.core.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 공유 파일·ZIP 안쪽 이름 규칙 검증. 안드로이드 기기 없이 JVM에서 돈다.
 */
class ExportNamesTest {

    @Test
    fun `파일 이름은 작품명과 화 수로 만든다`() {
        assertEquals("원피스 (12화).zip", ExportNames.fileName("원피스", 12, ".zip"))
        assertEquals("검은 바다 (3화).epub", ExportNames.fileName("검은 바다", 3, "epub"))
        assertEquals("이야기 1화.txt", ExportNames.fileName("이야기 1화", 0, ".txt"))
    }

    @Test
    fun `작품명이 없으면 기본 이름을 쓴다`() {
        assertEquals("내보내기.zip", ExportNames.fileName(null, 0, ".zip"))
        assertEquals("내보내기 (2화).zip", ExportNames.fileName("   ", 2, ".zip"))
    }

    @Test
    fun `파일 이름에 쓸 수 없는 글자를 바꾼다`() {
        // `/ : ? \ * | " < >` 는 파일 이름으로 쓸 수 없다(윈도우·안드로이드 공통).
        assertEquals("원피스_ 1부_ 최종.zip", ExportNames.fileName("원피스: 1부? 최종", 0, ".zip"))
        assertEquals("a_b_c.zip", ExportNames.fileName("a/b\\c", 0, ".zip"))
        assertEquals("제목.zip", ExportNames.fileName("  ..제목..  ", 0, ".zip"))
    }

    @Test
    fun `긴 작품명은 이름 길이 제한 안으로 줄인다`() {
        val name = ExportNames.fileName("가".repeat(200), 10, ".epub")
        assertTrue("이름이 너무 길어요: ${name.length}", name.length <= ExportNames.MAX_STEM_CHARS + ".epub".length)
        assertTrue(name.endsWith(".epub"))
        assertTrue(name.contains("(10화)"))
    }

    @Test
    fun `번호는 자리수에 맞춰 채운다`() {
        assertEquals("001", ExportNames.padded(1))
        assertEquals("012", ExportNames.padded(12))
        assertEquals("1234", ExportNames.padded(1234, 3))
        assertEquals("3", ExportNames.padded(3, 1))
        assertEquals("000", ExportNames.padded(0))
    }

    @Test
    fun `번호 폭은 화 수에 맞춰 최소 세 자리`() {
        assertEquals(3, ExportNames.widthFor(9))
        assertEquals(3, ExportNames.widthFor(999))
        assertEquals(4, ExportNames.widthFor(1000))
    }

    @Test
    fun `회차 폴더 이름은 번호와 제목을 함께 쓴다`() {
        assertEquals("001_원피스 1화", ExportNames.chapterFolderName(1, "원피스 1화"))
        // 파일 이름에 쓸 수 없는 글자는 폴더 이름에서도 바꾼다.
        assertEquals("002_1부_ 시작", ExportNames.chapterFolderName(2, "1부: 시작"))
        // 제목이 비면 '회차'로 채운다(경로가 비지 않게).
        assertEquals("003_회차", ExportNames.chapterFolderName(3, "   "))
    }

    @Test
    fun `회차 폴더 이름은 제목 길이를 제한한다`() {
        val name = ExportNames.chapterFolderName(1, "가".repeat(200))
        assertEquals("001_", name.take(4))
        assertTrue(
            "폴더 이름이 너무 길어요: ${name.length}",
            name.length <= 4 + ExportNames.MAX_ENTRY_TITLE_CHARS
        )
    }

    @Test
    fun `이미지 이름은 번호와 원본 확장자를 쓴다`() {
        assertEquals("001.jpg", ExportNames.imageEntryName(1, 3, "jpg"))
        assertEquals("002.png", ExportNames.imageEntryName(2, 3, ".PNG"))
        // 확장자를 모르면 jpg로 둔다.
        assertEquals("003.jpg", ExportNames.imageEntryName(3, 3, ""))
    }
}
