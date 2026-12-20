package com.kkabi.comicviewer.core.library

import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-2 저장소 모델 → [LibraryItem] 매핑·합치기 검증.
 * 실제로 앱이 저장하는 네 모델(보관함·즐겨찾기·저장본·최근 기록)이 [LibraryItem]의 어느 필드로 옮겨지는지 고정한다.
 */
class LibraryItemMapperTest {

    private val url = "https://www.CookMana.com/detail/123/1"

    @Test
    fun `보관함 항목을 LibraryItem으로 옮긴다`() {
        val entry = FavoritesStore.LibraryEntry(
            url = url,
            title = "원피스 1화",
            addedAt = 100L,
            lastReadAt = 200L,
            finished = false
        )

        val item = LibraryItemMapper.fromLibraryEntry(entry, isFavorite = true, isDownloaded = true)

        assertEquals(url, item.url)
        assertEquals("원피스 1화", item.title)
        assertEquals(100L, item.addedAtMillis)
        assertEquals(200L, item.lastReadAtMillis)
        assertTrue(item.isFavorite)
        assertTrue(item.isDownloaded)
        assertFalse(item.finished)
        assertEquals("cookmana.com", item.source)
        assertTrue(item.isStarted)
        assertFalse(item.isFinished)
    }

    @Test
    fun `완독한 보관함 항목은 읽음이면서 완독이다`() {
        val entry = FavoritesStore.LibraryEntry(
            url = url,
            title = "원피스",
            addedAt = 1L,
            lastReadAt = 2L,
            finished = true
        )

        val item = LibraryItemMapper.fromLibraryEntry(entry)

        assertTrue(item.finished)
        assertTrue(item.isFinished)
        assertTrue(item.isStarted)
        assertFalse(item.isInProgress)
        assertEquals(100, item.progressPercent)
    }

    @Test
    fun `즐겨찾기 항목은 isFavorite가 true다`() {
        val favorite = FavoritesStore.Favorite(url = url, title = "나루토", addedAt = 55L)

        val item = LibraryItemMapper.fromFavorite(favorite)

        assertEquals(url, item.url)
        assertEquals("나루토", item.title)
        assertEquals(55L, item.addedAtMillis)
        assertTrue(item.isFavorite)
        assertFalse(item.isDownloaded)
        assertFalse(item.isStarted)
        assertEquals("cookmana.com", item.source)
    }

    @Test
    fun `최근 기록은 읽은 수·전체 수·마지막으로 읽은 시각을 채운다`() {
        val recent = ReaderPositionStore.RecentChapter(
            url = url,
            title = "원피스 12화",
            index = 7,
            total = 20,
            updatedAt = 900L
        )

        val item = LibraryItemMapper.fromRecent(recent)

        assertEquals(url, item.url)
        assertEquals(7, item.readCount)
        assertEquals(20, item.totalCount)
        assertEquals(900L, item.lastReadAtMillis)
        assertEquals(900L, item.addedAtMillis)
        assertTrue(item.isStarted)
        assertTrue(item.isInProgress)
        assertFalse(item.isFinished)
        assertEquals(35, item.progressPercent)
    }

    @Test
    fun `최근 기록의 index가 0이어도 읽기 시작한 것으로 본다`() {
        val recent = ReaderPositionStore.RecentChapter(
            url = url,
            title = "원피스 1화",
            index = 0,
            total = 12,
            updatedAt = 123L
        )

        val item = LibraryItemMapper.fromRecent(recent)

        assertEquals(0, item.readCount)
        assertEquals(12, item.totalCount)
        assertTrue(item.isStarted)
        assertTrue(item.isRead)
        assertTrue(item.isInProgress)
        assertEquals(0, item.progressPercent)
        // index는 0부터라 최근 기록만으로는 완독이 되지 않는다.
        assertEquals(
            emptyList<LibraryItem>(),
            LibraryQueryEngine.filter(listOf(item), LibraryFilterState(readFilter = LibraryReadFilter.FINISHED))
        )
    }

    @Test
    fun `오프라인 저장본은 isDownloaded가 true이고 담긴 시각이 저장 시각이다`() {
        val summary = DownloadedChapterSummary(
            url = url,
            title = "원피스 3화",
            pageCount = 18,
            savedAtMillis = 777L,
            totalBytes = 12_345L
        )

        val item = LibraryItemMapper.fromDownloaded(summary)

        assertEquals(url, item.url)
        assertEquals("원피스 3화", item.title)
        assertTrue(item.isDownloaded)
        assertFalse(item.isFavorite)
        assertEquals(777L, item.addedAtMillis)
        assertEquals("cookmana.com", item.source)
    }

    @Test
    fun `저장소 네 곳을 주소 기준으로 합치고 다른 주소는 따로 둔다`() {
        val library = listOf(
            FavoritesStore.LibraryEntry(url = url, title = "원피스 1화", addedAt = 300L, lastReadAt = 500L, finished = false)
        )
        val favorites = listOf(
            FavoritesStore.Favorite(url = url, title = "원피스 1화", addedAt = 100L),
            FavoritesStore.Favorite(url = "https://a.test/fav-only", title = "즐겨찾기만", addedAt = 50L)
        )
        val downloads = listOf(
            DownloadedChapterSummary(url = url, title = "원피스 1화", pageCount = 10, savedAtMillis = 700L, totalBytes = 1L)
        )
        val recents = listOf(
            ReaderPositionStore.RecentChapter(url = url, title = "원피스 1화", index = 4, total = 10, updatedAt = 800L)
        )

        val merged = LibraryItemMapper.merge(library, favorites, downloads, recents)

        assertEquals(2, merged.size)
        val main = merged.first { it.url == url }
        assertEquals("원피스 1화", main.title)
        assertTrue(main.isFavorite)
        assertTrue(main.isDownloaded)
        assertEquals(4, main.readCount)
        assertEquals(10, main.totalCount)
        assertEquals(800L, main.lastReadAtMillis)
        assertEquals("처음 담긴 시각은 가장 이른 값이어야 해요", 100L, main.addedAtMillis)
        assertEquals("cookmana.com", main.source)
        assertFalse(main.finished)

        val favOnly = merged.first { it.url == "https://a.test/fav-only" }
        assertTrue(favOnly.isFavorite)
        assertFalse(favOnly.isStarted)
        assertEquals("a.test", favOnly.source)
    }

    @Test
    fun `merge는 완독 표시를 OR로 합친다`() {
        val library = listOf(
            FavoritesStore.LibraryEntry(url = url, title = "원피스", addedAt = 1L, lastReadAt = 0L, finished = true)
        )
        val recents = listOf(
            ReaderPositionStore.RecentChapter(url = url, title = "원피스 1화", index = 2, total = 10, updatedAt = 50L)
        )

        val merged = LibraryItemMapper.merge(library = library, recents = recents).single()

        assertTrue(merged.finished)
        assertTrue(merged.isFinished)
        assertEquals(2, merged.readCount)
        assertEquals(10, merged.totalCount)
        assertEquals(50L, merged.lastReadAtMillis)
        assertEquals(1L, merged.addedAtMillis)
    }

    @Test
    fun `merge는 빈 주소와 공백 주소를 건너뛴다`() {
        val library = listOf(
            FavoritesStore.LibraryEntry(url = "   ", title = "빈 주소", addedAt = 1L),
            FavoritesStore.LibraryEntry(url = "https://a.test/1", title = "정상", addedAt = 2L)
        )
        val favorites = listOf(FavoritesStore.Favorite(url = "", title = "빈 즐겨찾기", addedAt = 3L))

        val merged = LibraryItemMapper.merge(library = library, favorites = favorites)

        assertEquals(listOf("https://a.test/1"), merged.map { it.url })
    }

    @Test
    fun `merge는 기본값으로 빈 목록을 받으면 빈 목록이다`() {
        assertTrue(LibraryItemMapper.merge().isEmpty())
    }

    @Test
    fun `merge 결과를 엔진으로 검색하면 즐겨찾기와 저장본 항목도 찾는다`() {
        val favorites = listOf(
            FavoritesStore.Favorite(url = "https://a.test/1", title = "원피스", addedAt = 10L),
            FavoritesStore.Favorite(url = "https://a.test/2", title = "나루토", addedAt = 20L)
        )
        val downloads = listOf(
            DownloadedChapterSummary(url = "https://a.test/3", title = "블리치 1화", pageCount = 10, savedAtMillis = 30L, totalBytes = 1L)
        )

        val merged = LibraryItemMapper.merge(favorites = favorites, downloads = downloads)

        val downloaded = LibraryQueryEngine.apply(merged, LibraryFilterState(downloadedOnly = true))
        assertEquals(listOf("https://a.test/3"), downloaded.map { it.url })

        val favoritesOnly = LibraryQueryEngine.apply(merged, LibraryFilterState(favoritesOnly = true, query = "원피스"))
        assertEquals(listOf("https://a.test/1"), favoritesOnly.map { it.url })

        val allByTitle = LibraryQueryEngine.apply(merged, LibraryFilterState(sort = LibrarySort.TITLE_ASC))
        assertEquals(3, allByTitle.size)
    }

    @Test
    fun `hostOf는 www를 떼고 소문자 호스트만 남긴다`() {
        assertEquals("cookmana.com", LibraryItemMapper.hostOf("https://www.CookMana.com/detail/123/1?x=1#y"))
        assertEquals("kmana10.net", LibraryItemMapper.hostOf("https://kmana10.net/detail/1/252"))
        assertEquals("marumaru118.com", LibraryItemMapper.hostOf("marumaru118.com/webtoon/1"))
        assertEquals("", LibraryItemMapper.hostOf(""))
        assertEquals("", LibraryItemMapper.hostOf("   "))
    }

    @Test
    fun `보관함 항목에 작가와 태그를 넘기면 그대로 들어간다`() {
        val entry = FavoritesStore.LibraryEntry(url = url, title = "원피스", addedAt = 1L)

        val item = LibraryItemMapper.fromLibraryEntry(
            entry = entry,
            author = " 오다 에이치로 ",
            readCount = 3,
            totalCount = 12,
            tags = listOf("모험", "해적")
        )

        assertEquals("오다 에이치로", item.author)
        assertEquals(listOf("모험", "해적"), item.tags)
        assertEquals(25, item.progressPercent)
        // 넘긴 작가·태그로도 검색된다.
        assertEquals(
            listOf("원피스"),
            LibraryQueryEngine.apply(listOf(item), LibraryFilterState(query = "오다")).map { it.title }
        )
    }
}
