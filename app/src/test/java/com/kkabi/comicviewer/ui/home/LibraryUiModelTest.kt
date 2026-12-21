package com.kkabi.comicviewer.ui.home

import com.kkabi.comicviewer.core.DownloadedChapterSummary
import com.kkabi.comicviewer.core.FavoritesStore
import com.kkabi.comicviewer.core.ReaderPositionStore
import com.kkabi.comicviewer.core.library.LibraryFilterState
import com.kkabi.comicviewer.core.library.LibraryItem
import com.kkabi.comicviewer.core.library.LibraryItemMapper
import com.kkabi.comicviewer.core.library.LibraryQueryEngine
import com.kkabi.comicviewer.core.library.LibraryReadFilter
import com.kkabi.comicviewer.core.library.LibrarySort
import com.kkabi.comicviewer.ui.i18n.LibraryUiStrings
import com.kkabi.comicviewer.ui.viewer.FakeSharedPreferences
import com.kkabi.comicviewer.ui.viewer.ReaderUxSettings
import com.kkabi.comicviewer.ui.viewer.ScreenOrientationSettings
import com.kkabi.comicviewer.ui.viewer.SharpeningSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * P2-2 보관함 검색·필터·정렬 UI(`LibraryUiModel`·`LibraryUiStrings`·`LibraryFilterSettings`·`LibraryFilterBar`)의
 * 순수 로직과 화면·ViewModel 컴파일 연결을 JVM에서 고정한다.
 *
 * Android 런타임(Compose 렌더링·SharedPreferences·Activity) 없이 계산 규칙을 확인하고,
 * 컴파일된 클래스에서 보관함 화면·ViewModel·필터 막대·누수 계약을 검사한다.
 */
class LibraryUiModelTest {

    // ---------------------------------------------------------------- 칩 목록

    @Test
    fun `읽음 상태 필터 칩은 전체·안 읽음·읽음·읽는 중·완결 5개이고 하나만 선택된다`() {
        val chips = LibraryUiModel.readFilterChips(LibraryFilterState.DEFAULT)

        assertEquals(5, chips.size)
        assertEquals(
            listOf("전체", "안 읽음", "읽음", "읽는 중", "완결"),
            chips.map { it.label }
        )
        assertEquals(
            listOf(
                LibraryReadFilter.ALL,
                LibraryReadFilter.UNREAD,
                LibraryReadFilter.READ,
                LibraryReadFilter.IN_PROGRESS,
                LibraryReadFilter.FINISHED
            ),
            chips.map { it.filter }
        )
        assertTrue("기본은 전체만 선택", chips.single { it.selected }.filter == LibraryReadFilter.ALL)

        LibraryReadFilter.entries.forEach { filter ->
            val active = LibraryUiModel.readFilterChips(LibraryUiModel.withReadFilter(LibraryFilterState.DEFAULT, filter))
            assertEquals(1, active.count { it.selected })
            assertEquals(filter, active.single { it.selected }.filter)
        }
    }

    @Test
    fun `토글 칩은 다운로드 완료·즐겨찾기 2개이고 상태값을 따라 켜진다`() {
        val off = LibraryUiModel.toggleChips(LibraryFilterState.DEFAULT)
        assertEquals(listOf("다운로드 완료", "즐겨찾기"), off.map { it.label })
        assertEquals(listOf(LibraryToggle.DOWNLOADED, LibraryToggle.FAVORITES), off.map { it.toggle })
        assertTrue(off.none { it.selected })

        val downloaded = LibraryUiModel.toggleChips(LibraryFilterState(downloadedOnly = true))
        assertTrue(downloaded.single { it.toggle == LibraryToggle.DOWNLOADED }.selected)
        assertFalse(downloaded.single { it.toggle == LibraryToggle.FAVORITES }.selected)

        val both = LibraryUiModel.toggleChips(LibraryFilterState(downloadedOnly = true, favoritesOnly = true))
        assertTrue(both.all { it.selected })
    }

    @Test
    fun `정렬 칩은 최근 읽은 순·제목 순 2개이고 기본은 최근 읽은 순이다`() {
        val chips = LibraryUiModel.sortChips(LibraryFilterState.DEFAULT)
        assertEquals(listOf("최근 읽은 순", "제목 순"), chips.map { it.label })
        assertEquals(listOf(LibrarySort.RECENT_READ, LibrarySort.TITLE_ASC), chips.map { it.sort })
        assertTrue(chips.single { it.selected }.sort == LibrarySort.RECENT_READ)

        val title = LibraryUiModel.sortChips(LibraryFilterState(sort = LibrarySort.TITLE_ASC))
        assertEquals(1, title.count { it.selected })
        assertTrue(title.single { it.selected }.sort == LibrarySort.TITLE_ASC)
    }

    // ---------------------------------------------------------------- 상태 변환

    @Test
    fun `필터·정렬·토글 변환은 원래 상태를 바꾸지 않고 새 상태를 만든다`() {
        val base = LibraryFilterState.DEFAULT

        assertEquals(LibraryReadFilter.FINISHED, LibraryUiModel.withReadFilter(base, LibraryReadFilter.FINISHED).readFilter)
        assertEquals(LibrarySort.TITLE_ASC, LibraryUiModel.withSort(base, LibrarySort.TITLE_ASC).sort)
        assertTrue(LibraryUiModel.withDownloadedOnly(base, true).downloadedOnly)
        assertTrue(LibraryUiModel.withFavoritesOnly(base, true).favoritesOnly)

        val toggledOnce = LibraryUiModel.withToggle(base, LibraryToggle.DOWNLOADED)
        assertTrue(toggledOnce.downloadedOnly)
        assertFalse(toggledOnce.favoritesOnly)
        val toggledTwice = LibraryUiModel.withToggle(toggledOnce, LibraryToggle.DOWNLOADED)
        assertFalse(toggledTwice.downloadedOnly)

        val favOn = LibraryUiModel.withToggle(base, LibraryToggle.FAVORITES)
        assertTrue(favOn.favoritesOnly)
        assertFalse(favOn.downloadedOnly)

        // 기본 상태는 그대로다.
        assertTrue(base.isDefault)
        assertEquals(LibraryFilterState.DEFAULT, LibraryUiModel.reset())
    }

    @Test
    fun `검색어는 빈 값·공백이면 지워지고 200자를 넘으면 잘린다`() {
        assertEquals("", LibraryUiModel.sanitizeQuery(""))
        assertEquals("", LibraryUiModel.sanitizeQuery("   "))
        assertEquals("", LibraryUiModel.sanitizeQuery("\t\n"))
        assertEquals("원피스", LibraryUiModel.sanitizeQuery("원피스"))

        val long = "가".repeat(250)
        val sanitized = LibraryUiModel.sanitizeQuery(long)
        assertEquals(LibraryUiModel.MAX_QUERY_LENGTH, sanitized.length)
        assertEquals(200, sanitized.length)

        val state = LibraryUiModel.withQuery(LibraryFilterState.DEFAULT, "  ")
        assertEquals("", state.query)
        assertTrue("공백 검색어는 기본 상태", state.isDefault)

        val withText = LibraryUiModel.withQuery(LibraryFilterState.DEFAULT, "원피스")
        assertEquals("원피스", LibraryUiModel.displayQuery(withText))
        assertFalse(withText.isDefault)

        // 상태 안에 길이 초과 검색어가 들어 있어도 normalize가 200자로 자른다.
        assertEquals(
            200,
            LibraryUiModel.normalize(LibraryFilterState(query = long)).query.length
        )
    }

    @Test
    fun `검색어 입력은 입력 중 디바운스하고 비우기는 즉시 반영한다`() {
        assertTrue(LibraryUiModel.QUERY_DEBOUNCE_MILLIS > 0L)

        // 입력 중: 기다린다.
        assertEquals(
            LibraryUiModel.QUERY_DEBOUNCE_MILLIS,
            LibraryUiModel.debounceMillis(previousQuery = "", newQuery = "원")
        )
        assertEquals(
            LibraryUiModel.QUERY_DEBOUNCE_MILLIS,
            LibraryUiModel.debounceMillis(previousQuery = "원피", newQuery = "원피스")
        )
        // 비우기·공백뿐: 즉시.
        assertEquals(0L, LibraryUiModel.debounceMillis(previousQuery = "원피스", newQuery = ""))
        assertEquals(0L, LibraryUiModel.debounceMillis(previousQuery = "원피스", newQuery = "   "))
        assertTrue(LibraryUiModel.isImmediateQuery(""))
        assertTrue(LibraryUiModel.isImmediateQuery("  "))
        assertFalse(LibraryUiModel.isImmediateQuery("원피스"))
        // 이미 같은 값이면 기다릴 필요가 없다.
        assertEquals(0L, LibraryUiModel.debounceMillis(previousQuery = "원피스", newQuery = "원피스"))
        // 200자를 넘겨도 잘라서 같은 값인지 본다.
        val long = "가".repeat(200)
        assertEquals(0L, LibraryUiModel.debounceMillis(previousQuery = long, newQuery = long + "나"))
    }

    @Test
    fun `디바운스 중 적용 검색어가 초기화·변경되면 늦은 입력을 덮어쓰지 않는다`() {
        // 정상 입력 반영: 기다리는 사이 적용 검색어가 그대로이고 새 값이 다르면 반영한다.
        assertTrue(LibraryUiModel.shouldApplyDebouncedQuery(input = "원피스", appliedAtStart = "", appliedNow = ""))
        // 비우기 즉시 반영: 적용 검색어가 그대로이면 빈 값도 반영한다.
        assertTrue(LibraryUiModel.shouldApplyDebouncedQuery(input = "", appliedAtStart = "원피스", appliedNow = "원피스"))
        // 기다리는 사이 다른 값이 적용됐으면(복원·초기화 등) 뒤늦은 값으로 덮어쓰지 않는다.
        assertFalse(LibraryUiModel.shouldApplyDebouncedQuery(input = "원피스", appliedAtStart = "", appliedNow = "나루토"))
        assertFalse(LibraryUiModel.shouldApplyDebouncedQuery(input = "원피스", appliedAtStart = "나루토", appliedNow = ""))
        // 이미 반영된 값과 같거나 공백뿐이면 부를 필요가 없다.
        assertFalse(LibraryUiModel.shouldApplyDebouncedQuery(input = "원피스", appliedAtStart = "원피스", appliedNow = "원피스"))
        assertFalse(LibraryUiModel.shouldApplyDebouncedQuery(input = "   ", appliedAtStart = "", appliedNow = ""))
    }

    @Test
    fun `필터 초기화·복원 때만 검색 입력칸을 적용 검색어로 맞추고 입력 중에는 건드리지 않는다`() {
        // 다른 필터가 켜진 상태에서 검색어를 입력한 뒤 「필터 초기화」: 입력칸을 비운다(초기화).
        assertEquals(
            "",
            LibraryUiModel.syncedQueryInput(
                input = "원피스",
                appliedQuery = "",
                appliedQueryChanged = false,
                resetToDefault = true
            )
        )
        // 검색어가 이미 ""인 상태에서 필터만 초기화돼도 입력칸을 비운다.
        assertEquals(
            "",
            LibraryUiModel.syncedQueryInput(
                input = "원피스",
                appliedQuery = "",
                appliedQueryChanged = false,
                resetToDefault = true
            )
        )
        // 필터 칩만 바꼈을 때(검색어는 그대로) 입력 중인 글자를 지우면 안 된다.
        assertEquals(
            "원피스",
            LibraryUiModel.syncedQueryInput(
                input = "원피스",
                appliedQuery = "",
                appliedQueryChanged = false,
                resetToDefault = false
            )
        )
        // 밖에서 복원·변경으로 적용 검색어가 바뀌면 그 값으로 맞춘다.
        assertEquals(
            "나루토",
            LibraryUiModel.syncedQueryInput(
                input = "원피스",
                appliedQuery = "나루토",
                appliedQueryChanged = true,
                resetToDefault = false
            )
        )
        // 공백뿐인 적용 검색어는 빈 값으로 맞춘다.
        assertEquals(
            "",
            LibraryUiModel.syncedQueryInput(
                input = "원피스",
                appliedQuery = "   ",
                appliedQueryChanged = true,
                resetToDefault = false
            )
        )
    }

    @Test
    fun `HomeScreen의 필터 초기화 경합 보완이 컴파일된 화면 모델에 연결돼 있다`() {
        val model = compiledTexts("com/kkabi/comicviewer/ui/home", "LibraryUiModel")
        assertTrue(model.contains("shouldApplyDebouncedQuery"))
        assertTrue(model.contains("syncedQueryInput"))

        val home = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeScreenKt")
        assertTrue(home.contains("shouldApplyDebouncedQuery"))
        assertTrue(home.contains("syncedQueryInput"))
        assertTrue(home.contains("rememberUpdatedState"))
        assertTrue(home.contains("filterActive"))
    }

    @Test
    fun `필터 활성 여부는 검색어·읽음 필터·토글·정렬 중 하나라도 기본값이 아니면 참이다`() {
        assertFalse(LibraryUiModel.filterActive(LibraryFilterState.DEFAULT))
        assertFalse("공백 검색어는 활성 아님", LibraryUiModel.filterActive(LibraryFilterState(query = "   ")))
        assertTrue(LibraryUiModel.filterActive(LibraryFilterState(query = "원피스")))
        assertTrue(LibraryUiModel.filterActive(LibraryFilterState(readFilter = LibraryReadFilter.UNREAD)))
        assertTrue(LibraryUiModel.filterActive(LibraryFilterState(downloadedOnly = true)))
        assertTrue(LibraryUiModel.filterActive(LibraryFilterState(favoritesOnly = true)))
        assertTrue(LibraryUiModel.filterActive(LibraryFilterState(sort = LibrarySort.TITLE_ASC)))
    }

    // ---------------------------------------------------------------- 요약 · 빈 결과

    @Test
    fun `결과 건수 요약은 전체 N · 표시 M 형식이고 음수는 0으로 본다`() {
        assertEquals("전체 12 · 표시 5", LibraryUiModel.summary(12, 5))
        assertEquals("전체 4 · 표시 4", LibraryUiModel.summary(4, 4))
        assertEquals("전체 4 · 표시 0", LibraryUiModel.summary(4, 0))
        assertEquals("전체 0 · 표시 0", LibraryUiModel.summary(-3, -1))
    }

    @Test
    fun `빈 결과 안내는 항목은 있는데 표시가 0일 때만 보이고 초기화 버튼을 포함한다`() {
        val empty = LibraryUiModel.emptyResult(total = 4, shown = 0)
        assertTrue(empty.visible)
        assertEquals("조건에 맞는 작품이 없어요", empty.title)
        assertTrue(empty.body.isNotBlank())
        assertEquals("필터 초기화", empty.resetLabel)

        // 표시할 항목이 있으면 빈 결과가 아니다.
        assertFalse(LibraryUiModel.emptyResult(total = 4, shown = 1).visible)
        // 원래 목록이 비어 있으면 기존 보관함 빈 화면을 쓰므로 새 빈 결과가 아니다.
        assertFalse(LibraryUiModel.emptyResult(total = 0, shown = 0).visible)
        assertFalse(LibraryUiModel.emptyResult(total = 0, shown = 2).visible)
    }

    // ---------------------------------------------------------------- 엔진 연동 (merge → query)

    private val urlA = "https://site.test/detail/a"
    private val urlB = "https://site.test/detail/b"
    private val urlC = "https://site.test/detail/c"
    private val urlD = "https://site.test/detail/d"

    private fun mergedItems(): List<LibraryItem> = LibraryItemMapper.merge(
        library = listOf(
            FavoritesStore.LibraryEntry(url = urlA, title = "원피스", addedAt = 100L, lastReadAt = 500L, finished = false),
            FavoritesStore.LibraryEntry(url = urlB, title = "나루토", addedAt = 200L, lastReadAt = 300L, finished = true)
        ),
        favorites = listOf(
            FavoritesStore.Favorite(url = urlC, title = "블리치", addedAt = 150L)
        ),
        downloads = listOf(
            DownloadedChapterSummary(
                url = urlD,
                title = "진격의 거인",
                pageCount = 20,
                savedAtMillis = 400L,
                totalBytes = 1_000L
            )
        ),
        recents = listOf(
            ReaderPositionStore.RecentChapter(url = urlA, title = "원피스 1화", index = 5, total = 10, updatedAt = 900L)
        )
    )

    @Test
    fun `merge한 네 저장소 항목을 기본 상태로 검색·필터·정렬하면 엔진 결과와 같다`() {
        val items = mergedItems()
        assertEquals(4, items.size)

        val state = LibraryFilterState.DEFAULT
        val result = LibraryUiModel.query(items, state)

        assertEquals(LibraryQueryEngine.apply(items, state), result.items)
        assertEquals(4, result.total)
        assertEquals(4, result.shown)
        assertEquals("전체 4 · 표시 4", result.summary)
        assertFalse(result.filterActive)
        assertFalse(result.emptyResult.visible)

        // 기본 정렬(최근 읽은 순): 최근 읽은 원피스 → 완독한 나루토 → 최신 읽기 없는 항목끼리 제목 순.
        assertEquals(listOf(urlA, urlB, urlC, urlD), result.items.map { it.url })
    }

    @Test
    fun `읽음 상태 필터 5종이 보관함 목록을 정확히 거른다`() {
        val items = mergedItems()

        fun urls(filter: LibraryReadFilter): List<String> =
            LibraryUiModel.query(items, LibraryFilterState(readFilter = filter)).items.map { it.url }.sorted()

        // 원피스: 이어보기(5/10) → 읽는 중, 나루토: 완독, 블리치·진격: 시작 전(안 읽음)
        assertEquals(listOf(urlA, urlB, urlC, urlD), urls(LibraryReadFilter.ALL))
        assertEquals(listOf(urlC, urlD), urls(LibraryReadFilter.UNREAD))
        assertEquals(listOf(urlA, urlB), urls(LibraryReadFilter.READ))
        assertEquals(listOf(urlA), urls(LibraryReadFilter.IN_PROGRESS))
        assertEquals(listOf(urlB), urls(LibraryReadFilter.FINISHED))
    }

    @Test
    fun `다운로드 완료·즐겨찾기 토글과 검색어 필터가 목록과 요약에 반영된다`() {
        val items = mergedItems()

        val downloaded = LibraryUiModel.query(items, LibraryFilterState(downloadedOnly = true))
        assertEquals(listOf(urlD), downloaded.items.map { it.url })
        assertEquals("전체 4 · 표시 1", downloaded.summary)
        assertTrue(downloaded.filterActive)
        assertFalse(downloaded.emptyResult.visible)

        val favorites = LibraryUiModel.query(items, LibraryFilterState(favoritesOnly = true))
        assertEquals(listOf(urlC), favorites.items.map { it.url })

        val byTitle = LibraryUiModel.query(items, LibraryFilterState(query = "진격"))
        assertEquals(listOf(urlD), byTitle.items.map { it.url })

        // 제목·작가 검색(작가는 UI 모델이 아니라 LibraryItem에서 직접 들어온다).
        val withAuthor = listOf(
            LibraryItem(url = "https://site.test/1", title = "원피스", author = "오다 에이치로"),
            LibraryItem(url = "https://site.test/2", title = "나루토", author = "키시모토 마사시")
        )
        val byAuthor = LibraryUiModel.query(withAuthor, LibraryFilterState(query = "오다"))
        assertEquals(listOf("https://site.test/1"), byAuthor.items.map { it.url })
        assertEquals("전체 2 · 표시 1", byAuthor.summary)

        // 여러 단어는 모두 만족해야 한다(AND).
        val andQuery = LibraryUiModel.query(withAuthor, LibraryFilterState(query = "원피스 마사시"))
        assertEquals(0, andQuery.shown)
        assertTrue(andQuery.emptyResult.visible)
        assertEquals("전체 2 · 표시 0", andQuery.summary)
    }

    @Test
    fun `제목 순 정렬은 가나다 순으로 바꾼다`() {
        val items = mergedItems()
        val sorted = LibraryUiModel.query(items, LibraryFilterState(sort = LibrarySort.TITLE_ASC))
        assertEquals(
            listOf("나루토", "블리치", "원피스", "진격의 거인"),
            sorted.items.map { it.title }
        )
        assertEquals(LibraryQueryEngine.sort(items, LibrarySort.TITLE_ASC), sorted.items)
    }

    @Test
    fun `검색·필터 결과가 0건이면 빈 결과 안내가 켜지고 초기화 후 원래 목록이 돌아온다`() {
        val items = mergedItems()
        val filtered = LibraryFilterState(query = "없는 작품 제목", readFilter = LibraryReadFilter.FINISHED, downloadedOnly = true)

        val empty = LibraryUiModel.query(items, filtered)
        assertEquals(0, empty.shown)
        assertEquals(4, empty.total)
        assertEquals("전체 4 · 표시 0", empty.summary)
        assertTrue(empty.filterActive)
        assertTrue(empty.emptyResult.visible)
        assertEquals("필터 초기화", empty.emptyResult.resetLabel)

        // 「필터 초기화」 = 기본 상태로 되돌리면 전체가 다시 보인다.
        val reset = LibraryUiModel.query(items, LibraryUiModel.reset())
        assertEquals(4, reset.shown)
        assertEquals("전체 4 · 표시 4", reset.summary)
        assertFalse(reset.filterActive)
        assertFalse(reset.emptyResult.visible)
    }

    @Test
    fun `빈 목록에 검색해도 새 빈 결과가 아니라 기존 빈 보관함 상태다`() {
        val result = LibraryUiModel.query(emptyList(), LibraryFilterState(query = "원피스"))
        assertEquals(0, result.total)
        assertEquals(0, result.shown)
        assertEquals("전체 0 · 표시 0", result.summary)
        assertTrue(result.filterActive)
        assertFalse(result.emptyResult.visible)
    }

    // ---------------------------------------------------------------- 카드 표시

    @Test
    fun `카드 배지는 완독·읽는 중·안 읽음을 구분하고 부제와 완독 알약을 만든다`() {
        val unread = LibraryItem(url = "https://site.test/u", title = "안읽음")
        val reading = LibraryItem(url = "https://site.test/r", title = "읽는중", readCount = 2, totalCount = 10, lastReadAtMillis = 100L)
        val finishedByFlag = LibraryItem(url = "https://site.test/f1", title = "완독1", finished = true)
        val finishedByCount = LibraryItem(url = "https://site.test/f2", title = "완독2", readCount = 10, totalCount = 10)

        assertEquals(LibraryBadge.UNREAD, LibraryUiModel.badgeOf(unread))
        assertEquals(LibraryBadge.IN_PROGRESS, LibraryUiModel.badgeOf(reading))
        assertEquals(LibraryBadge.FINISHED, LibraryUiModel.badgeOf(finishedByFlag))
        assertEquals(LibraryBadge.FINISHED, LibraryUiModel.badgeOf(finishedByCount))

        assertEquals("안 읽음", LibraryUiModel.badgeLabel(unread))
        assertEquals("읽는 중", LibraryUiModel.badgeLabel(reading))
        assertEquals("완독", LibraryUiModel.badgeLabel(finishedByFlag))

        assertEquals("읽는 중 · 3분 전", LibraryUiModel.cardSubtitle(reading, "3분 전"))
        assertEquals("안 읽음", LibraryUiModel.cardSubtitle(unread, ""))
        assertEquals("완독 · 방금", LibraryUiModel.cardSubtitle(finishedByFlag, "방금"))

        assertNull(LibraryUiModel.cardBadgePill(unread))
        assertNull(LibraryUiModel.cardBadgePill(reading))
        assertEquals("완독", LibraryUiModel.cardBadgePill(finishedByFlag))
        assertEquals("완독", LibraryUiModel.cardBadgePill(finishedByCount))
    }

    // ---------------------------------------------------------------- 문구

    @Test
    fun `LibraryUiStrings는 빈 문구가 없고 P2-2 필수 문구를 담는다`() {
        val values = LibraryUiStrings::class.java.declaredFields
            .filter { it.type == String::class.java }
            .map { it.isAccessible = true; it.get(LibraryUiStrings) as String }
        assertTrue(values.isNotEmpty())
        assertTrue("빈 문구가 있어요", values.none { it.isBlank() })

        assertEquals("제목·작가 검색", LibraryUiStrings.searchPlaceholder)
        assertEquals("보관함 검색", LibraryUiStrings.searchLabel)
        assertEquals("검색어 지우기", LibraryUiStrings.clearSearch)
        assertEquals("전체", LibraryUiStrings.readFilterAll)
        assertEquals("안 읽음", LibraryUiStrings.readFilterUnread)
        assertEquals("읽음", LibraryUiStrings.readFilterRead)
        assertEquals("읽는 중", LibraryUiStrings.readFilterInProgress)
        assertEquals("완결", LibraryUiStrings.readFilterFinished)
        assertEquals("다운로드 완료", LibraryUiStrings.toggleDownloaded)
        assertEquals("즐겨찾기", LibraryUiStrings.toggleFavorites)
        assertEquals("최근 읽은 순", LibraryUiStrings.sortRecentRead)
        assertEquals("제목 순", LibraryUiStrings.sortTitleAsc)
        assertEquals("전체 %d · 표시 %d", LibraryUiStrings.summaryFormat)
        assertEquals("필터 초기화", LibraryUiStrings.resetFilters)

        assertEquals("전체 7 · 표시 3", LibraryUiStrings.summary(7, 3))
        assertNotEquals(LibraryUiStrings.chipState(true), LibraryUiStrings.chipState(false))
        assertEquals("필터: 전체", LibraryUiStrings.filterDescription("전체"))
        assertEquals("정렬: 제목 순", LibraryUiStrings.sortDescription("제목 순"))
        assertTrue(LibraryUiStrings.resetDescription(3).contains("필터 초기화"))
        assertEquals("필터 초기화", LibraryUiStrings.resetDescription(0))
    }

    @Test
    fun `읽음 상태 필터와 정렬 이름은 서로 다르고 비어 있지 않다`() {
        val filterLabels = LibraryReadFilter.entries.map { LibraryUiStrings.readFilterLabel(it) }
        assertTrue(filterLabels.all { it.isNotBlank() })
        assertEquals("읽음 필터 이름이 겹쳐요: $filterLabels", 5, filterLabels.toSet().size)

        val sortLabels = LibrarySort.entries.map { LibraryUiStrings.sortLabel(it) }
        assertTrue(sortLabels.all { it.isNotBlank() })
        assertEquals(2, sortLabels.toSet().size)
    }

    @Test
    fun `UiStrings는 수정하지 않고 LibraryUiStrings만 별도 파일로 컴파일된다`() {
        val uiStrings = compiledTexts("com/kkabi/comicviewer/ui/i18n", "UiStrings", "StringsKt")
        assertFalse(uiStrings.contains(LibraryUiStrings.searchPlaceholder))
        assertFalse(uiStrings.contains(LibraryUiStrings.resetFilters))
        assertFalse(uiStrings.contains(LibraryUiStrings.summaryFormat))
        assertFalse(uiStrings.contains(LibraryUiStrings.sortRecentRead))
        assertFalse(uiStrings.contains(LibraryUiStrings.emptyResultTitle))

        val library = compiledTexts("com/kkabi/comicviewer/ui/i18n", "LibraryUiStrings")
        assertTrue(library.contains(LibraryUiStrings.searchPlaceholder))
        assertTrue(library.contains(LibraryUiStrings.resetFilters))
        assertTrue(library.contains(LibraryUiStrings.summaryFormat))
        assertTrue(library.contains(LibraryUiStrings.emptyResultTitle))
    }

    // ---------------------------------------------------------------- LibraryFilterSettings 저장

    private val prefs = FakeSharedPreferences()

    private fun newSettings() = LibraryFilterSettings(prefs)

    @Test
    fun `보관함 필터 설정의 기본값은 기본 상태이고 저장된 값이 없으면 기본 상태로 읽는다`() {
        assertEquals(LibraryFilterState.DEFAULT, newSettings().current())
        assertTrue(newSettings().current().isDefault)
    }

    @Test
    fun `검색어·읽음 필터·토글·정렬이 JSON으로 저장되고 새 인스턴스에서도 그대로 복원된다`() {
        val state = LibraryFilterState(
            query = "원피스 \"오다\"",
            readFilter = LibraryReadFilter.IN_PROGRESS,
            downloadedOnly = true,
            favoritesOnly = true,
            sort = LibrarySort.TITLE_ASC
        )
        newSettings().set(state)

        assertEquals(state, newSettings().current())
        assertEquals(state.toJson(), prefs.getString(LibraryFilterSettings.KEY_FILTER_STATE, null))
        // 코어의 JSON 복원과 같은 결과다.
        assertEquals(
            LibraryFilterState.fromJson(state.toJson()),
            newSettings().current()
        )

        // 상태마다 골고루 왕복.
        LibraryReadFilter.entries.forEach { filter ->
            val next = LibraryFilterState(query = "검색", readFilter = filter, sort = LibrarySort.TITLE_ASC)
            newSettings().set(next)
            assertEquals(next, newSettings().current())
        }
        LibraryFilterState.DEFAULT.let {
            newSettings().set(it)
            assertEquals(LibraryFilterState.DEFAULT, newSettings().current())
        }
    }

    @Test
    fun `저장된 JSON이 깨졌거나 모르는 값이면 예외 없이 기본값으로 읽는다`() {
        listOf("{broken", "[]", "null", "", "   ").forEach { raw ->
            prefs.edit().putString(LibraryFilterSettings.KEY_FILTER_STATE, raw).apply()
            assertEquals("raw=$raw", LibraryFilterState.DEFAULT, newSettings().current())
        }

        prefs.edit().putString(
            LibraryFilterSettings.KEY_FILTER_STATE,
            """{"v":1,"query":"원","readFilter":"BOGUS","downloadedOnly":true,"favoritesOnly":false,"sort":"BOGUS"}"""
        ).apply()
        val restored = newSettings().current()
        assertEquals("원", restored.query)
        assertEquals(LibraryReadFilter.ALL, restored.readFilter)
        assertEquals(LibrarySort.RECENT_READ, restored.sort)
        assertTrue(restored.downloadedOnly)
        assertFalse(restored.favoritesOnly)
    }

    @Test
    fun `저장할 때 검색어를 다듬고 공백뿐이면 지우며 200자를 넘기지 않는다`() {
        newSettings().set(LibraryFilterState(query = "   "))
        assertEquals("", newSettings().current().query)
        assertTrue(newSettings().current().isDefault)
        assertEquals(LibraryFilterState.DEFAULT.toJson(), prefs.getString(LibraryFilterSettings.KEY_FILTER_STATE, null))

        newSettings().set(LibraryFilterState(query = "가".repeat(260)))
        assertEquals(200, newSettings().current().query.length)

        newSettings().reset()
        assertEquals(LibraryFilterState.DEFAULT, newSettings().current())
    }

    @Test
    fun `저장 파일은 kkabi_reader이고 키는 기존 리더 설정 키와 겹치지 않는다`() {
        assertEquals("kkabi_reader", LibraryFilterSettings.PREFERENCES_NAME)
        assertEquals(SharpeningSettings.PREFERENCES_NAME, LibraryFilterSettings.PREFERENCES_NAME)
        assertEquals(ScreenOrientationSettings.PREFERENCES_NAME, LibraryFilterSettings.PREFERENCES_NAME)
        assertEquals(ReaderUxSettings.PREFERENCES_NAME, LibraryFilterSettings.PREFERENCES_NAME)
        assertEquals("library_filter_state", LibraryFilterSettings.KEY_FILTER_STATE)

        val keys = listOf(
            LibraryFilterSettings.KEY_FILTER_STATE,
            SharpeningSettings.KEY,
            ScreenOrientationSettings.KEY,
            ReaderUxSettings.KEY_AUTO_SCROLL_SPEED,
            ReaderUxSettings.KEY_TAP_ZONE_PRESET,
            ReaderUxSettings.KEY_NIGHT_WARMTH,
            "auto_delete_read_chapters"
        )
        assertEquals("설정 키가 겹쳐요: $keys", keys.size, keys.toSet().size)
    }

    // ---------------------------------------------------------------- 컴파일 연결 · 누수 계약

    @Test
    fun `LibraryUiModel과 화면 모델은 Android와 Compose 없이 컴파일되는 순수 모델이다`() {
        val model = compiledTexts(
            "com/kkabi/comicviewer/ui/home",
            "LibraryUiModel",
            "LibraryQueryResult",
            "LibraryEmptyResult",
            "LibraryReadFilterChip",
            "LibrarySortChip",
            "LibraryToggle",
            "LibraryToggleChip",
            "LibraryBadge"
        )
        for (needle in listOf(
            "sanitizeQuery", "debounceMillis", "isImmediateQuery", "displayQuery", "normalize",
            "withQuery", "withReadFilter", "withSort", "withDownloadedOnly", "withFavoritesOnly",
            "withToggle", "reset", "filterActive", "readFilterChips", "toggleChips", "sortChips",
            "summary", "emptyResult", "query", "badgeOf", "badgeLabel", "cardSubtitle", "cardBadgePill",
            "LibraryQueryEngine", "apply"
        )) {
            assertTrue("컴파일된 LibraryUiModel에 누락: $needle", model.contains(needle))
        }
        assertFalse("Android 참조 없음", model.contains("Landroid/"))
        assertFalse("Context 참조 없음", model.contains("Landroid/content/Context;"))
        assertFalse("Compose UI 참조 없음", model.contains("androidx/compose/ui/"))
        assertFalse("Composable 참조 없음", model.contains("Composable"))
        assertFalse("MutableState 참조 없음", model.contains("MutableState"))
        assertFalse("GlobalScope 없음", model.contains("GlobalScope"))
        assertFalse("WebView 없음", model.contains("WebView"))
        assertFalse("저장소(DataStore) 모델 직접 참조 없음", model.contains("FavoritesStore"))
    }

    @Test
    fun `LibraryFilterSettings는 applicationContext로만 만들고 Activity를 참조하지 않는다`() {
        val text = compiledTexts("com/kkabi/comicviewer/ui/home", "LibraryFilterSettings")
        for (needle in listOf(
            "getApplicationContext", "getSharedPreferences", "kkabi_reader", "library_filter_state",
            "toJson", "fromJson"
        )) {
            assertTrue("컴파일된 LibraryFilterSettings에 누락: $needle", text.contains(needle))
        }
        assertFalse("Activity 참조 없음", text.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", text.contains("GlobalScope"))
        assertFalse("WebView 없음", text.contains("WebView"))
    }

    @Test
    fun `ReaderViewModel은 보관함 필터 상태를 저장소와 연결하고 Activity를 보관하지 않는다`() {
        val vm = compiledTexts("com/kkabi/comicviewer/ui", "ReaderViewModel")
        for (needle in listOf(
            "LibraryFilterSettings", "LibraryUiModel", "LibraryFilterState",
            "getLibraryFilter", "updateLibraryFilter", "setLibraryQuery",
            "chooseLibraryReadFilter", "toggleLibraryDownloadedOnly", "toggleLibraryFavoritesOnly",
            "chooseLibrarySort", "resetLibraryFilter"
        )) {
            assertTrue("컴파일된 ReaderViewModel에 누락: $needle", vm.contains(needle))
        }
        assertFalse("Activity 참조 없음", vm.contains("Landroid/app/Activity;"))
        assertFalse("GlobalScope 없음", vm.contains("GlobalScope"))
    }

    @Test
    fun `HomeScreen은 보관함 목록을 merge·query 모델과 필터 막대에 연결하고 기존 목록을 유지한다`() {
        val home = compiledTexts("com/kkabi/comicviewer/ui/home", "HomeScreenKt")
        for (needle in listOf(
            "LibraryItemMapper", "merge", "LibraryUiModel", "query", "LibraryFilterState",
            "LibraryFilterBar", "LibraryEmptyResultView",
            "debounceMillis", "setLibraryQuery", "updateLibraryFilter", "resetLibraryFilter",
            "LibraryFilterBar", "getLibraryFilter", "delay", "LaunchedEffect", "rememberSaveable",
            // 기존 탭·카드·삭제·즐겨찾기·저장됨·큐 연결 유지
            "RecentList", "FavoriteList", "OfflineFolderList", "LibraryClearRow", "ChapterCard",
            "DigQueueSheet", "DigQueueBadge", "DigNoticeCard", "BrowserWindow"
        )) {
            assertTrue("컴파일된 HomeScreen에 누락: $needle", home.contains(needle))
        }
        assertTrue("저장소 네 곳을 합친다", home.contains("getFavorites") || home.contains("merge"))
        assertTrue("필터 초기화 안내 문구", home.contains(LibraryUiStrings.filtersReset))
        assertFalse("GlobalScope 없음", home.contains("GlobalScope"))
    }

    @Test
    fun `LibraryFilterBar는 검색창·필터 칩·토글·정렬·빈 결과를 접근성 라벨과 함께 그린다`() {
        val bar = compiledTexts("com/kkabi/comicviewer/ui/home", "LibraryFilterBarKt")
        for (needle in listOf(
            "LibraryFilterBar", "LibraryFilterChip", "LibraryEmptyResultView", "LibraryUiModel",
            "LibraryUiStrings", "BasicTextField", "semantics", "setSelected", "setContentDescription",
            "setStateDescription", "readFilterChips", "toggleChips", "sortChips", "withReadFilter",
            "withToggle", "withSort", "filterActive", "LibraryEmptyResult",
            LibraryUiStrings.searchLabel, LibraryUiStrings.clearSearch, LibraryUiStrings.resetFilters,
            LibraryUiStrings.readFilterGroupDescription, LibraryUiStrings.toggleGroupDescription,
            LibraryUiStrings.sortGroupDescription, "chipState",
            LibraryUiStrings.emptyResultIconDescription
        )) {
            assertTrue("컴파일된 LibraryFilterBar에 누락: $needle", bar.contains(needle))
        }
        assertFalse("GlobalScope 없음", bar.contains("GlobalScope"))
        assertFalse("Activity 참조 없음", bar.contains("Landroid/app/Activity;"))
        assertFalse("WebView 없음", bar.contains("WebView"))
    }

    // ---------------------------------------------------------------- 컴파일된 클래스 읽기

    private fun compiledTexts(pkgPath: String, vararg prefixes: String): String {
        val loader = LibraryUiModelTest::class.java.classLoader!!
        val anchor = prefixes.firstOrNull()?.let { loader.getResource("$pkgPath/$it.class") }
            ?: throw AssertionError("기준 클래스를 찾지 못했어요: $pkgPath/${prefixes.firstOrNull()}.class")
        val sb = StringBuilder()
        when (anchor.protocol) {
            "file" -> {
                val dir = java.io.File(anchor.toURI()).parentFile
                dir?.listFiles()?.sortedBy { it.name }?.forEach { f ->
                    if (f.isFile && f.name.endsWith(".class") && prefixes.any { f.name.startsWith(it) }) {
                        sb.append(f.readBytes().toString(Charsets.UTF_8))
                    }
                }
            }

            "jar" -> {
                val conn = anchor.openConnection() as java.net.JarURLConnection
                val jar = conn.jarFile
                for (entry in jar.entries()) {
                    val name = entry.name.substringAfterLast('/')
                    if (entry.name.startsWith(pkgPath) && name.endsWith(".class") && prefixes.any { name.startsWith(it) }) {
                        jar.getInputStream(entry).use { sb.append(it.readBytes().toString(Charsets.UTF_8)) }
                    }
                }
            }

            else -> throw AssertionError("지원하지 않는 클래스 위치: ${anchor.protocol}")
        }
        return sb.toString()
    }
}
