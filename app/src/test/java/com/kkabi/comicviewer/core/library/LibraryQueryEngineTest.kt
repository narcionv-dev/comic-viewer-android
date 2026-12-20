package com.kkabi.comicviewer.core.library

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-2 보관함 검색·필터·정렬 엔진 검증.
 *
 * - 검색: 제목·작가, 대소문자 무시, 한글/영문, 앞뒤·연속 공백, 여러 단어(AND)
 * - 필터: 읽음(READ/UNREAD/IN_PROGRESS/FINISHED) · 다운로드 완료 · 즐겨찾기 조합
 * - 정렬: 최근 읽은 순(RECENT_READ, 제목 동률 처리) · 제목 순(TITLE_ASC, 한글 가나다·영문·숫자 자연 순)
 * - 필터 상태 저장(JSON 왕복·깨진 값 안전 복원)
 * - 성능: 1,000개 항목 검색·필터·정렬 300ms 이내
 */
class LibraryQueryEngineTest {

    private fun item(
        url: String = "https://example.test/1",
        title: String,
        author: String = "",
        favorite: Boolean = false,
        downloaded: Boolean = false,
        read: Int = 0,
        total: Int = 0,
        lastReadAt: Long = 0L,
        addedAt: Long = 0L,
        tags: List<String> = emptyList(),
        source: String = "example.test",
        finished: Boolean = false
    ): LibraryItem = LibraryItem(
        url = url,
        title = title,
        author = author,
        isFavorite = favorite,
        isDownloaded = downloaded,
        readCount = read,
        totalCount = total,
        lastReadAtMillis = lastReadAt,
        addedAtMillis = addedAt,
        tags = tags,
        source = source,
        finished = finished
    )

    private fun titles(items: List<LibraryItem>): List<String> = items.map { it.title }

    // ---------------------------------------------------------------- 검색

    @Test
    fun `빈 검색어와 공백만 있는 검색어는 모든 항목과 일치한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "원피스", lastReadAt = 20L),
            item(url = "https://a.test/2", title = "나루토", lastReadAt = 10L)
        )

        assertEquals(listOf("원피스", "나루토"), titles(LibraryQueryEngine.apply(items, LibraryFilterState())))
        assertEquals(
            listOf("원피스", "나루토"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "")))
        )
        assertEquals(
            listOf("원피스", "나루토"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "   \t\n  ")))
        )
    }

    @Test
    fun `제목 검색은 영문 대소문자를 구분하지 않는다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "ONE PIECE 12화"),
            item(url = "https://a.test/2", title = "Naruto 1화")
        )

        assertEquals(
            listOf("ONE PIECE 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "one piece")))
        )
        assertEquals(
            listOf("ONE PIECE 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "PIECE")))
        )
        assertEquals(
            listOf("Naruto 1화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "nArUtO")))
        )
    }

    @Test
    fun `제목 검색은 한글 부분 일치와 앞뒤 공백을 무시한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "[독점] 원피스 12화"),
            item(url = "https://a.test/2", title = "나루토 1화")
        )

        assertEquals(
            listOf("[독점] 원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "  원피스  ")))
        )
        assertEquals(
            listOf("[독점] 원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "\t원피\t")))
        )
        assertTrue(
            LibraryQueryEngine.apply(items, LibraryFilterState(query = "블리치")).isEmpty()
        )
    }

    @Test
    fun `검색은 제목뿐 아니라 작가에서도 찾고 영문 작가는 대소문자를 무시한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "원피스", author = "오다 에이치로"),
            item(url = "https://a.test/2", title = "Naruto", author = "Masashi KISHIMOTO")
        )

        assertEquals(
            listOf("원피스"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "에이치로")))
        )
        assertEquals(
            listOf("원피스"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "오다")))
        )
        assertEquals(
            listOf("Naruto"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "kishimoto")))
        )
    }

    @Test
    fun `여러 단어 검색은 모든 단어가 제목이나 작가에 있어야 한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "원피스 12화", author = "오다 에이치로"),
            item(url = "https://a.test/2", title = "원피스 13화", author = "다른 작가"),
            item(url = "https://a.test/3", title = "나루토", author = "오다 에이치로")
        )

        // 제목의 "원피스" + 작가의 "오다" → 둘 다 만족하는 항목만.
        assertEquals(
            listOf("원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "원피스 오다")))
        )
        // 단어 순서는 상관없다.
        assertEquals(
            listOf("원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "오다 원피스")))
        )
        // 둘 다 제목에 있는 경우(제목 + 회차 번호).
        assertEquals(
            listOf("원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "원피스 12화")))
        )
        // 한 단어라도 없으면 빼야 한다.
        assertTrue(LibraryQueryEngine.apply(items, LibraryFilterState(query = "원피스 블리치")).isEmpty())
    }

    @Test
    fun `검색어 가운데의 연속 공백은 하나처럼 다룬다`() {
        val items = listOf(item(url = "https://a.test/1", title = "원피스 12화"))

        assertEquals(
            listOf("원피스 12화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = "원피스      12화")))
        )
    }

    @Test
    fun `검색은 유니코드 정규화가 다른 한글도 같게 찾는다`() {
        // "원"은 완성형(NFC)과 자모 분리형(NFD)이 다르게 생겼지만 같은 글자다.
        val nfd = java.text.Normalizer.normalize("원피스", java.text.Normalizer.Form.NFD)
        val items = listOf(item(url = "https://a.test/1", title = "원피스 1화"))

        assertEquals(
            listOf("원피스 1화"),
            titles(LibraryQueryEngine.apply(items, LibraryFilterState(query = nfd)))
        )
    }

    @Test
    fun `검색 결과가 없으면 빈 목록을 돌려준다`() {
        val items = listOf(item(url = "https://a.test/1", title = "원피스"))

        assertTrue(LibraryQueryEngine.apply(items, LibraryFilterState(query = "없는제목")).isEmpty())
    }

    @Test
    fun `검색·필터·정렬은 원본 목록과 항목을 바꾸지 않는다`() {
        val input = listOf(
            item(url = "https://a.test/1", title = "나루토", lastReadAt = 10L),
            item(url = "https://a.test/2", title = "원피스", lastReadAt = 20L, favorite = true)
        )
        val snapshot = input.toList()

        val result = LibraryQueryEngine.apply(input, LibraryFilterState(query = "원", favoritesOnly = true))

        assertEquals(listOf("원피스"), titles(result))
        assertEquals("원본 목록 순서가 바뀌면 안 된다", snapshot, input)
        assertEquals("나루토", input[0].title)
        assertEquals(10L, input[0].lastReadAtMillis)
    }

    @Test
    fun `빈 목록은 어떤 상태에서도 빈 목록이다`() {
        assertTrue(LibraryQueryEngine.apply(emptyList(), LibraryFilterState(query = "원피스")).isEmpty())
        assertTrue(LibraryQueryEngine.filter(emptyList(), LibraryFilterState(favoritesOnly = true)).isEmpty())
        assertTrue(LibraryQueryEngine.sort(emptyList(), LibrarySort.TITLE_ASC).isEmpty())
    }

    // ---------------------------------------------------------------- 읽음 필터

    @Test
    fun `UNREAD는 시작하지 않은 항목만 고른다`() {
        val neverRead = item(url = "https://a.test/1", title = "안 읽음")
        val readByTime = item(url = "https://a.test/2", title = "시간으로 읽음", lastReadAt = 5L)
        val readByCount = item(url = "https://a.test/3", title = "수로 읽음", read = 2, total = 10)
        val finished = item(url = "https://a.test/4", title = "완독", finished = true)
        val items = listOf(neverRead, readByTime, readByCount, finished)

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.UNREAD))

        assertEquals(listOf("안 읽음"), titles(result))
        assertTrue(neverRead.isStarted.not())
        assertTrue(readByTime.isStarted)
        assertTrue(readByCount.isStarted)
        assertTrue(finished.isStarted)
    }

    @Test
    fun `READ는 읽은 적 있는 항목과 완독한 항목을 모두 고른다`() {
        val unread = item(url = "https://a.test/1", title = "안 읽음")
        val inProgress = item(url = "https://a.test/2", title = "읽는 중", read = 1, total = 5, lastReadAt = 5L)
        val finishedByFlag = item(url = "https://a.test/3", title = "완독 표시", finished = true)
        val finishedByCount = item(url = "https://a.test/4", title = "다 읽음", read = 5, total = 5)
        val items = listOf(unread, inProgress, finishedByFlag, finishedByCount)

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.READ))

        assertEquals(listOf("읽는 중", "완독 표시", "다 읽음"), titles(result))
    }

    @Test
    fun `READ와 UNREAD는 겹치지 않고 모든 항목을 나눈다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "a", lastReadAt = 1L),
            item(url = "https://a.test/2", title = "b"),
            item(url = "https://a.test/3", title = "c", read = 3, total = 10, lastReadAt = 3L),
            item(url = "https://a.test/4", title = "d", finished = true),
            item(url = "https://a.test/5", title = "e", read = 10, total = 10)
        )

        val read = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.READ))
        val unread = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.UNREAD))

        assertEquals(4, read.size)
        assertEquals(1, unread.size)
        assertTrue(read.none { it in unread })
        assertEquals(items.size, (read + unread).size)
    }

    @Test
    fun `IN_PROGRESS는 읽는 중이지만 완독하지 않은 항목만 고른다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "안 읽음"),
            item(url = "https://a.test/2", title = "읽는 중", read = 2, total = 5, lastReadAt = 5L),
            item(url = "https://a.test/3", title = "완독 표시", finished = true),
            item(url = "https://a.test/4", title = "다 읽음", read = 5, total = 5),
            item(url = "https://a.test/5", title = "시간만 있음", lastReadAt = 9L)
        )

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.IN_PROGRESS))

        assertEquals(listOf("읽는 중", "시간만 있음"), titles(result))
    }

    @Test
    fun `FINISHED는 완독 표시가 있거나 전체를 다 읽은 항목을 고른다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "안 읽음"),
            item(url = "https://a.test/2", title = "읽는 중", read = 4, total = 5, lastReadAt = 5L),
            item(url = "https://a.test/3", title = "완독 표시", finished = true),
            item(url = "https://a.test/4", title = "정확히 다 읽음", read = 5, total = 5),
            item(url = "https://a.test/5", title = "초과해서 읽음", read = 7, total = 5),
            item(url = "https://a.test/6", title = "전체 수 모름", read = 2)
        )

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(readFilter = LibraryReadFilter.FINISHED))

        assertEquals(listOf("완독 표시", "정확히 다 읽음", "초과해서 읽음"), titles(result))
    }

    @Test
    fun `읽은 수만 있어도 읽음으로 보고 완독 표시가 없으면 읽는 중이다`() {
        val item = item(url = "https://a.test/1", title = "기록만", read = 3)

        assertTrue(item.isStarted)
        assertTrue(item.isRead)
        assertTrue(item.isInProgress)
        assertFalse(item.isFinished)
        assertEquals(
            listOf("기록만"),
            titles(LibraryQueryEngine.filter(listOf(item), LibraryFilterState(readFilter = LibraryReadFilter.READ)))
        )
        assertEquals(
            listOf("기록만"),
            titles(LibraryQueryEngine.filter(listOf(item), LibraryFilterState(readFilter = LibraryReadFilter.IN_PROGRESS)))
        )
    }

    // ---------------------------------------------------------------- 다운로드·즐겨찾기·조합

    @Test
    fun `다운로드 완료 필터는 저장본이 있는 항목만 남긴다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "저장됨", downloaded = true, lastReadAt = 2L),
            item(url = "https://a.test/2", title = "저장 안 됨", lastReadAt = 1L)
        )

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(downloadedOnly = true))

        assertEquals(listOf("저장됨"), titles(result))
    }

    @Test
    fun `즐겨찾기 필터는 즐겨찾기 항목만 남긴다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "보통", lastReadAt = 2L),
            item(url = "https://a.test/2", title = "즐겨찾기", favorite = true, lastReadAt = 1L)
        )

        val result = LibraryQueryEngine.filter(items, LibraryFilterState(favoritesOnly = true))

        assertEquals(listOf("즐겨찾기"), titles(result))
    }

    @Test
    fun `읽음 필터와 다운로드·즐겨찾기 필터는 모두 만족하는 항목만 남긴다`() {
        val allMatch = item(
            url = "https://a.test/1",
            title = "모두 맞음",
            downloaded = true,
            favorite = true,
            read = 2,
            total = 5,
            lastReadAt = 30L
        )
        val notFavorite = item(
            url = "https://a.test/2",
            title = "즐겨찾기 아님",
            downloaded = true,
            read = 1,
            total = 5,
            lastReadAt = 20L
        )
        val notDownloaded = item(
            url = "https://a.test/3",
            title = "저장 안 됨",
            favorite = true,
            read = 1,
            total = 5,
            lastReadAt = 10L
        )
        val unread = item(
            url = "https://a.test/4",
            title = "안 읽음",
            downloaded = true,
            favorite = true
        )
        val items = listOf(notFavorite, allMatch, notDownloaded, unread)

        val result = LibraryQueryEngine.apply(
            items,
            LibraryFilterState(
                readFilter = LibraryReadFilter.READ,
                downloadedOnly = true,
                favoritesOnly = true
            )
        )

        assertEquals(listOf("모두 맞음"), titles(result))
    }

    @Test
    fun `검색어와 필터·정렬을 한꺼번에 적용한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "원피스 12화", favorite = true, read = 1, total = 5, lastReadAt = 10L),
            item(url = "https://a.test/2", title = "원피스 3화", favorite = true, read = 4, total = 5, lastReadAt = 30L),
            item(url = "https://a.test/3", title = "원피스 1화", favorite = true),
            item(url = "https://a.test/4", title = "나루토 1화", favorite = true, read = 1, total = 5, lastReadAt = 40L),
            item(url = "https://a.test/5", title = "원피스 5화", favorite = false, read = 1, total = 5, lastReadAt = 50L)
        )

        val state = LibraryFilterState(
            query = "원피스",
            readFilter = LibraryReadFilter.READ,
            favoritesOnly = true,
            sort = LibrarySort.TITLE_ASC
        )
        val result = LibraryQueryEngine.apply(items, state)

        assertEquals(listOf("원피스 3화", "원피스 12화"), titles(result))
    }

    @Test
    fun `조건이 하나라도 맞지 않으면 빈 목록이다`() {
        val items = listOf(item(url = "https://a.test/1", title = "원피스", favorite = true))

        val state = LibraryFilterState(
            query = "원피스",
            readFilter = LibraryReadFilter.READ,
            downloadedOnly = true
        )

        assertTrue(LibraryQueryEngine.apply(items, state).isEmpty())
        assertFalse(LibraryQueryEngine.matches(items[0], state))
        assertTrue(LibraryQueryEngine.matches(items[0], LibraryFilterState(query = "원피스")))
    }

    // ---------------------------------------------------------------- 정렬

    @Test
    fun `RECENT_READ는 마지막으로 읽은 시각 내림차순으로 정렬한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "오래전", lastReadAt = 10L),
            item(url = "https://a.test/2", title = "방금", lastReadAt = 300L),
            item(url = "https://a.test/3", title = "안 읽음", lastReadAt = 0L),
            item(url = "https://a.test/4", title = "중간", lastReadAt = 100L)
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.RECENT_READ)

        assertEquals(listOf("방금", "중간", "오래전", "안 읽음"), titles(result))
    }

    @Test
    fun `RECENT_READ에서 읽은 시각이 같으면 제목 순으로 정렬한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "다나", lastReadAt = 50L),
            item(url = "https://a.test/2", title = "가나", lastReadAt = 50L),
            item(url = "https://a.test/3", title = "나나", lastReadAt = 50L)
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.RECENT_READ)

        assertEquals(listOf("가나", "나나", "다나"), titles(result))
    }

    @Test
    fun `TITLE_ASC는 한글 가나다 순으로 정렬한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "바사아"),
            item(url = "https://a.test/2", title = "가나다"),
            item(url = "https://a.test/3", title = "하"),
            item(url = "https://a.test/4", title = "나다라")
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(listOf("가나다", "나다라", "바사아", "하"), titles(result))
    }

    @Test
    fun `TITLE_ASC는 영문을 대소문자 구분 없이 알파벳 순으로 정렬한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "cherry"),
            item(url = "https://a.test/2", title = "Banana"),
            item(url = "https://a.test/3", title = "apple")
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(listOf("apple", "Banana", "cherry"), titles(result))
    }

    @Test
    fun `TITLE_ASC는 숫자를 글자 순이 아니라 자연 순으로 비교한다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "원피스 10화"),
            item(url = "https://a.test/2", title = "원피스 2화"),
            item(url = "https://a.test/3", title = "원피스 1화"),
            item(url = "https://a.test/4", title = "원피스 20화")
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(listOf("원피스 1화", "원피스 2화", "원피스 10화", "원피스 20화"), titles(result))
    }

    @Test
    fun `TITLE_ASC는 앞의 0을 같은 값으로 보고 짧은 쪽을 먼저 둔다`() {
        val items = listOf(
            item(url = "https://a.test/1", title = "제목 02"),
            item(url = "https://a.test/2", title = "제목 2"),
            item(url = "https://a.test/3", title = "제목 03")
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(listOf("제목 2", "제목 02", "제목 03"), titles(result))
    }

    @Test
    fun `TITLE_ASC에서 제목이 같으면 주소 순으로 정렬한다`() {
        val items = listOf(
            item(url = "https://a.test/b", title = "같은 제목"),
            item(url = "https://a.test/a", title = "같은 제목")
        )

        val result = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(listOf("https://a.test/a", "https://a.test/b"), result.map { it.url })
    }

    @Test
    fun `제목이 비어 있는 항목도 주소를 써서 정렬한다`() {
        val items = listOf(
            item(url = "https://b.test/2", title = "가나다"),
            item(url = "https://a.test/1", title = "  ")
        )

        val sorted = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)
        val recent = LibraryQueryEngine.sort(items, LibrarySort.RECENT_READ)

        assertEquals(2, sorted.size)
        assertEquals(2, recent.size)
        assertTrue(sorted.map { it.url }.containsAll(listOf("https://a.test/1", "https://b.test/2")))
    }

    @Test
    fun `정렬은 항목을 잃거나 늘리지 않는다`() {
        val items = (1..50).map { i ->
            item(
                url = "https://a.test/$i",
                title = if (i % 2 == 0) "제목 $i" else "가나다 $i",
                lastReadAt = (i % 7).toLong()
            )
        }

        val byRecent = LibraryQueryEngine.sort(items, LibrarySort.RECENT_READ)
        val byTitle = LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC)

        assertEquals(50, byRecent.size)
        assertEquals(50, byTitle.size)
        assertEquals(items.toSet(), byRecent.toSet())
        assertEquals(items.toSet(), byTitle.toSet())
    }

    // ---------------------------------------------------------------- 항목 계산 값

    @Test
    fun `진행률은 읽은 수와 전체 수로 계산한다`() {
        assertEquals(50, item(url = "https://a.test/1", title = "a", read = 5, total = 10).progressPercent)
        assertEquals(100, item(url = "https://a.test/1", title = "a", read = 10, total = 10).progressPercent)
        assertEquals(100, item(url = "https://a.test/1", title = "a", read = 20, total = 10).progressPercent)
        assertEquals(0, item(url = "https://a.test/1", title = "a", read = 0, total = 10).progressPercent)
        assertEquals(0, item(url = "https://a.test/1", title = "a", read = 3).progressPercent)
        assertEquals(100, item(url = "https://a.test/1", title = "a", finished = true).progressPercent)
        assertEquals(0, item(url = "https://a.test/1", title = "a").progressPercent)
    }

    @Test
    fun `아무 기록이 없으면 읽지 않음이고 시작만 하면 읽는 중이다`() {
        val unread = item(url = "https://a.test/1", title = "a")
        val started = item(url = "https://a.test/2", title = "b", lastReadAt = 1L)

        assertFalse(unread.isStarted)
        assertFalse(unread.isRead)
        assertFalse(unread.isInProgress)
        assertFalse(unread.isFinished)

        assertTrue(started.isStarted)
        assertTrue(started.isRead)
        assertTrue(started.isInProgress)
        assertFalse(started.isFinished)
        assertEquals("https://a.test/1", unread.id)
    }

    // ---------------------------------------------------------------- 필터 상태 저장

    @Test
    fun `필터 상태를 JSON으로 저장하고 그대로 복원한다`() {
        val state = LibraryFilterState(
            query = "원피스",
            readFilter = LibraryReadFilter.IN_PROGRESS,
            downloadedOnly = true,
            favoritesOnly = true,
            sort = LibrarySort.TITLE_ASC
        )

        val restored = LibraryFilterState.fromJson(state.toJson())

        assertEquals(state, restored)
        assertFalse(state.isDefault)
    }

    @Test
    fun `기본 상태도 JSON 왕복이 된다`() {
        val restored = LibraryFilterState.fromJson(LibraryFilterState.DEFAULT.toJson())

        assertEquals(LibraryFilterState.DEFAULT, restored)
        assertEquals(LibraryFilterState(), LibraryFilterState.DEFAULT)
        assertTrue(LibraryFilterState.DEFAULT.isDefault)
    }

    @Test
    fun `toJson은 따옴표와 역슬래시가 든 검색어도 안전하게 왕복한다`() {
        val state = LibraryFilterState(query = "a\"b\\c\n원피스")

        val json = state.toJson()

        assertTrue(json.contains("\\\""))
        assertEquals(state, LibraryFilterState.fromJson(json))
    }

    @Test
    fun `빈 문자열이나 깨진 JSON은 기본 상태로 복원한다`() {
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson(null))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson(""))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson("   "))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson("not json"))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson("[]"))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson("{\"query\":"))
        assertEquals(LibraryFilterState.DEFAULT, LibraryFilterState.fromJson("{\"query\":123}"))
    }

    @Test
    fun `모르는 필터 이름과 정렬 이름은 기본값으로 복원한다`() {
        val restored = LibraryFilterState.fromJson(
            "{\"query\":\"원피스\",\"readFilter\":\"NEW_FILTER\",\"sort\":\"RANDOM\",\"downloadedOnly\":true,\"favoritesOnly\":false}"
        )

        assertEquals("원피스", restored.query)
        assertEquals(LibraryReadFilter.ALL, restored.readFilter)
        assertEquals(LibrarySort.RECENT_READ, restored.sort)
        assertTrue(restored.downloadedOnly)
        assertFalse(restored.favoritesOnly)
    }

    @Test
    fun `일부 필드만 있는 JSON은 나머지를 기본값으로 채운다`() {
        val restored = LibraryFilterState.fromJson("{\"query\":\"나루토\"}")

        assertEquals(LibraryFilterState(query = "나루토"), restored)
        assertEquals(LibraryReadFilter.ALL, restored.readFilter)
        assertEquals(LibrarySort.RECENT_READ, restored.sort)
        assertFalse(restored.downloadedOnly)
        assertFalse(restored.favoritesOnly)
    }

    @Test
    fun `검색어는 저장할 때 200자를 넘기지 않는다`() {
        val longQuery = "가".repeat(300)
        val json = LibraryFilterState(query = longQuery).toJson()

        val restored = LibraryFilterState.fromJson(json)

        assertEquals(200, restored.query.length)
        assertEquals("가".repeat(200), restored.query)
    }

    @Test
    fun `모든 읽음 필터 값이 enum에 있다`() {
        assertEquals(
            listOf("ALL", "UNREAD", "READ", "IN_PROGRESS", "FINISHED"),
            LibraryReadFilter.values().map { it.name }
        )
        assertEquals(listOf("RECENT_READ", "TITLE_ASC"), LibrarySort.values().map { it.name })
    }

    // ---------------------------------------------------------------- 성능

    @Test
    fun `1000개 항목을 300ms 안에 검색·필터·정렬한다`() {
        val koreanTitles = listOf("원피스", "나루토", "블리치", "슬램덩크", "진격의 거인", "귀멸의 칼날", "주술회전", "체인소맨")
        val englishTitles = listOf("One Piece", "Naruto", "Bleach", "Slam Dunk", "Attack on Titan")
        val authors = listOf("오다 에이치로", "키시모토 마사시", "쿠보 타이토", "이노우에 다케히코", "Hajime Isayama")
        val items = (0 until 1000).map { i ->
            val title = if (i % 3 == 0) {
                "${englishTitles[i % englishTitles.size]} ${i + 1}"
            } else {
                "${koreanTitles[i % koreanTitles.size]} ${(i % 120) + 1}화"
            }
            LibraryItem(
                url = "https://example.test/work/$i",
                title = title,
                author = authors[i % authors.size],
                isFavorite = i % 5 == 0,
                isDownloaded = i % 4 == 0,
                readCount = i % 15,
                totalCount = 40,
                lastReadAtMillis = if (i % 7 == 0) 0L else (i * 7919L) % 50_000L + 1L,
                addedAtMillis = i.toLong(),
                tags = listOf("태그${i % 10}"),
                source = "example.test"
            )
        }
        // 워밍업(클래스 로딩·JIT)으로 첫 호출 비용을 타이머 밖으로 뺀다.
        val warmup = LibraryFilterState(
            query = "원피스",
            readFilter = LibraryReadFilter.IN_PROGRESS,
            downloadedOnly = true,
            favoritesOnly = true,
            sort = LibrarySort.TITLE_ASC
        )
        repeat(3) {
            LibraryQueryEngine.apply(items, warmup)
            LibraryQueryEngine.apply(items, LibraryFilterState())
        }

        val searchAndTitle = LibraryFilterState(
            query = "원피스",
            readFilter = LibraryReadFilter.READ,
            downloadedOnly = true,
            favoritesOnly = true,
            sort = LibrarySort.TITLE_ASC
        )

        val start = System.nanoTime()
        val filtered = LibraryQueryEngine.apply(items, searchAndTitle)
        val elapsedMs = (System.nanoTime() - start) / 1_000_000L

        assertTrue("검색·필터·정렬 결과가 있어야 해요", filtered.isNotEmpty())
        assertTrue("1,000개 처리에 ${elapsedMs}ms가 걸려 300ms를 넘었어요", elapsedMs < 300L)

        val startSort = System.nanoTime()
        val recent = LibraryQueryEngine.apply(items, LibraryFilterState())
        val sortElapsedMs = (System.nanoTime() - startSort) / 1_000_000L

        assertEquals(1000, recent.size)
        assertTrue("최근 읽은 순 정렬에 ${sortElapsedMs}ms가 걸려 300ms를 넘었어요", sortElapsedMs < 300L)

        // 결과가 실제로 최근 읽은 순인지 앞쪽 몇 개만 확인한다.
        for (i in 1 until minOf(recent.size, 50)) {
            assertTrue(
                "최근 읽은 순이어야 해요: ${recent[i - 1].lastReadAtMillis} < ${recent[i].lastReadAtMillis}",
                recent[i - 1].lastReadAtMillis >= recent[i].lastReadAtMillis
            )
        }
    }
}
