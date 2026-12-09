package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 화 제목·주소로 작품(시리즈)을 짐작하는 규칙 검증.
 *
 * 페이지에서 작품명을 찾지 못했거나 작품 정보가 없는 예전 저장본을 읽을 때 이 규칙이 쓰인다.
 * 안드로이드 없이 JVM에서 그대로 돈다.
 */
class SeriesInfoTest {

    // ------------------------------------------------------------ 제목에서 작품명

    @Test
    fun `제목 끝의 회차 표시를 떼어 작품명만 남긴다`() {
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 12화"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 - 12화"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 12 회"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스12화"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 제12화"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("[독점] 원피스 12화"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 12화 완결"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 #12"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 Ep.12"))
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스 Chapter 12"))
        assertEquals("One Piece", SeriesInfo.titleFromChapterTitle("One Piece 12"))
    }

    @Test
    fun `회차 표시가 없으면 제목을 그대로 쓴다`() {
        assertEquals("원피스", SeriesInfo.titleFromChapterTitle("원피스"))
        // 숫자만 있는 작품명은 회차로 오해해 지우지 않는다.
        assertEquals("1984", SeriesInfo.titleFromChapterTitle("1984"))
        assertEquals("나 혼자만 레벨업", SeriesInfo.titleFromChapterTitle("  나 혼자만 레벨업  "))
    }

    @Test
    fun `제목이 회차 표시뿐이면 작품명을 알 수 없다`() {
        assertNull(SeriesInfo.titleFromChapterTitle("12화"))
        assertNull(SeriesInfo.titleFromChapterTitle("제3회"))
        assertNull(SeriesInfo.titleFromChapterTitle(""))
        assertNull(SeriesInfo.titleFromChapterTitle("   "))
    }

    @Test
    fun `회차 번호를 읽어 폴더 안 순서를 정할 수 있다`() {
        assertEquals(12, SeriesInfo.chapterNumber("원피스 12화"))
        assertEquals(3, SeriesInfo.chapterNumber("원피스 - 3화"))
        assertEquals(7, SeriesInfo.chapterNumber("원피스7화"))
        assertNull(SeriesInfo.chapterNumber("원피스"))
        assertNull(SeriesInfo.chapterNumber("1984"))
    }

    // ------------------------------------------------------------ 주소에서 작품 키

    @Test
    fun `주소 끝의 회차 번호만 떼어 작품 키를 만든다`() {
        assertEquals("site.com/comic", SeriesInfo.keyFromUrl("https://site.com/comic/12"))
        assertEquals("site.com/series-a", SeriesInfo.keyFromUrl("https://site.com/series-a/3?ref=list"))
        // 작품 번호까지는 남긴다(회차 번호만 뗀다).
        assertEquals("site.com/detail/1234", SeriesInfo.keyFromUrl("https://site.com/detail/1234/567"))
        assertEquals("site.com/detail/1234", SeriesInfo.keyFromUrl("https://site.com/detail/1234"))
        // www는 떼어 같은 사이트로 묶는다.
        assertEquals("site.com/comic", SeriesInfo.keyFromUrl("https://www.site.com/comic/7"))
        assertEquals(SeriesInfo.keyFromUrl("https://site.com/comic/7"), SeriesInfo.keyFromUrl("http://SITE.com/comic/8"))
    }

    @Test
    fun `작품명이 없으면 주소에서 이름을 짐작한다`() {
        // 주소의 마지막 작품 조각을 사람이 읽기 좋게 바꾼다.
        assertEquals("my comic", SeriesInfo.titleFromUrl("https://site.com/my-comic/12"))
        assertEquals("site.com", SeriesInfo.titleFromUrl("https://site.com/12"))
    }

    // ------------------------------------------------------------ 합치기

    @Test
    fun `페이지에서 찾은 작품 정보가 있으면 그대로 쓴다`() {
        val series = SeriesInfo.resolve(
            title = "12화",
            url = "https://site.com/comic/12",
            seriesTitle = "원피스",
            seriesKey = "site.com/detail/99"
        )
        assertEquals("원피스", series.title)
        assertEquals("site.com/detail/99", series.key)
    }

    @Test
    fun `작품 정보가 없으면 제목 그러고도 없으면 주소로 채운다`() {
        val fromTitle = SeriesInfo.resolve("원피스 12화", "https://site.com/comic/12")
        assertEquals("원피스", fromTitle.title)
        assertEquals("site.com/comic", fromTitle.key)

        val fromUrlOnly = SeriesInfo.resolve("12화", "https://site.com/my-comic/12")
        assertEquals("my comic", fromUrlOnly.title)

        // 빈 값이 들어와도 키가 비지 않는다(같은 작품이 한 칸에 모이게).
        val blank = SeriesInfo.resolve("", "", seriesTitle = "  ", seriesKey = "  ")
        assertTrue(blank.key.isNotBlank())
        assertTrue(blank.title.isNotBlank())
    }

    @Test
    fun `화 오브젝트가 자기 작품을 스스로 정한다`() {
        val chapter = ComicChapter(
            title = "원피스 12화",
            url = "https://site.com/comic/12",
            seriesTitle = "원피스",
            seriesKey = "site.com/comic"
        )
        assertEquals(SeriesRef("site.com/comic", "원피스"), chapter.series())

        val plain = ComicChapter(title = "3화", url = "https://site.com/hero/3")
        assertEquals("hero", plain.series().title)
    }
}
