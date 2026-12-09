package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 저장된 화를 작품별 폴더로 묶는 계산 검증.
 *
 * 작품 정보가 있는 화와, 예전에 저장해 작품 정보가 없는 화가 섞여 있어도 같은 작품끼리 묶여야 한다.
 */
class SeriesFoldersTest {

    private fun summary(
        title: String,
        url: String,
        savedAtMillis: Long = 1_000L,
        bytes: Long = 100L,
        seriesTitle: String? = null,
        seriesKey: String? = null
    ) = DownloadedChapterSummary(
        url = url,
        title = title,
        pageCount = 3,
        savedAtMillis = savedAtMillis,
        totalBytes = bytes,
        seriesTitle = seriesTitle,
        seriesKey = seriesKey
    )

    @Test
    fun `같은 작품의 화가 한 폴더로 묶인다`() {
        val items = listOf(
            summary("원피스 12화", "https://site.com/comic/12", 1_200L, 300L, "원피스", "site.com/comic"),
            summary("원피스 13화", "https://site.com/comic/13", 1_300L, 200L, "원피스", "site.com/comic"),
            summary("나루토 1화", "https://site.com/comic/naruto/1", 1_100L, 500L)
        )

        val folders = SeriesFolders.group(items)

        assertEquals(2, folders.size)
        // 가장 최근에 저장한 폴더가 먼저다.
        assertEquals("원피스", folders[0].title)
        assertEquals(2, folders[0].chapterCount)
        assertEquals(500L, folders[0].totalBytes)
        assertEquals(1_300L, folders[0].latestSavedAtMillis)
        assertEquals("나루토", folders[1].title)
        assertEquals(1, folders[1].chapterCount)
    }

    @Test
    fun `작품 정보가 없는 예전 저장본도 제목과 주소로 같은 폴더에 들어간다`() {
        // 저장본(형식 1)에는 seriesTitle·seriesKey가 없어 null이다.
        val items = listOf(
            summary("원피스 12화", "https://site.com/comic/12"),
            summary("원피스 - 13화", "https://site.com/comic/13"),
            summary("원피스12화", "https://site.com/comic/12") // 같은 화가 두 번 저장된 경우도 한 폴더
        )

        val folders = SeriesFolders.group(items)

        assertEquals(1, folders.size)
        assertEquals("원피스", folders[0].title)
        assertEquals(3, folders[0].chapterCount)
        assertEquals("site.com/comic", folders[0].key)
    }

    @Test
    fun `회차 번호가 모두 있으면 폴더 안이 번호 순이다`() {
        val items = listOf(
            summary("원피스 3화", "https://site.com/comic/3", 1_300L),
            summary("원피스 1화", "https://site.com/comic/1", 1_100L),
            summary("원피스 2화", "https://site.com/comic/2", 1_200L)
        )

        val chapters = SeriesFolders.group(items).single().chapters

        assertEquals(listOf("원피스 1화", "원피스 2화", "원피스 3화"), chapters.map { it.title })
    }

    @Test
    fun `회차 번호를 모르면 저장한 순서대로 둔다`() {
        val items = listOf(
            summary("프롤로그", "https://site.com/comic/0", 1_300L),
            summary("원피스 1화", "https://site.com/comic/1", 1_100L)
        )

        val chapters = SeriesFolders.group(items).single().chapters

        assertEquals(listOf("원피스 1화", "프롤로그"), chapters.map { it.title })
    }

    @Test
    fun `폴더 이름은 가장 최근에 저장한 화의 작품명을 따른다`() {
        val items = listOf(
            summary("12화", "https://site.com/comic/12", 1_000L, seriesTitle = "옛 제목", seriesKey = "site.com/comic"),
            summary("13화", "https://site.com/comic/13", 2_000L, seriesTitle = "새 제목", seriesKey = "site.com/comic")
        )

        assertEquals("새 제목", SeriesFolders.group(items).single().title)
    }

    @Test
    fun `저장된 화가 없으면 폴더도 없다`() {
        assertTrue(SeriesFolders.group(emptyList()).isEmpty())
    }
}
