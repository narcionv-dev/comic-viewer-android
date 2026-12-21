package com.kkabi.comicviewer.ui.home

import com.kkabi.comicviewer.core.library.LibraryFilterState
import com.kkabi.comicviewer.core.library.LibraryItem
import com.kkabi.comicviewer.core.library.LibraryQueryEngine
import com.kkabi.comicviewer.core.library.LibraryReadFilter
import com.kkabi.comicviewer.core.library.LibrarySort
import com.kkabi.comicviewer.ui.i18n.LibraryUiStrings

/** 보관함 화면의 빠른 토글 필터 한 갈래. */
enum class LibraryToggle {
    DOWNLOADED,
    FAVORITES
}

/** 읽음 상태 필터 칩 하나의 화면 모델. */
data class LibraryReadFilterChip(
    val filter: LibraryReadFilter,
    val label: String,
    val selected: Boolean
)

/** 토글 필터 칩 하나의 화면 모델. */
data class LibraryToggleChip(
    val toggle: LibraryToggle,
    val label: String,
    val selected: Boolean
)

/** 정렬 칩 하나의 화면 모델. */
data class LibrarySortChip(
    val sort: LibrarySort,
    val label: String,
    val selected: Boolean
)

/** 검색·필터 결과가 비었을 때 보여 주는 빈 상태 안내. */
data class LibraryEmptyResult(
    val visible: Boolean,
    val title: String,
    val body: String,
    val resetLabel: String
)

/** [LibraryUiModel.query]가 돌려주는 목록 화면 모델. */
data class LibraryQueryResult(
    val items: List<LibraryItem>,
    val total: Int,
    val shown: Int,
    val summary: String,
    val emptyResult: LibraryEmptyResult,
    val filterActive: Boolean
)

/** 카드에 붙는 읽음 상태 배지. */
enum class LibraryBadge {
    UNREAD,
    IN_PROGRESS,
    FINISHED
}

/**
 * P2-2 보관함 검색·필터·정렬 UI의 순수 Kotlin 모델.
 *
 * Android·Compose를 전혀 참조하지 않는다. [LibraryFilterState]를 그대로 받아
 * 화면이 바로 그릴 수 있는 칩 목록·요약 문구·빈 결과 안내·카드 배지로 바꾸고,
 * [LibraryQueryEngine.apply]를 호출해 실제로 걸러진 목록을 만든다.
 *
 * - 검색어 입력: [sanitizeQuery]로 정리(최대 [MAX_QUERY_LENGTH]자, 빈 값·공백은 ""), [withQuery]로 반영.
 * - 디바운스: [debounceMillis]가 입력 중에는 [QUERY_DEBOUNCE_MILLIS]를, 비우기·같은 값은 0(즉시)을 돌려준다.
 * - 칩: [readFilterChips]·[toggleChips]·[sortChips]가 라벨과 선택 상태를 함께 돌려준다.
 * - 요약: [summary] = "전체 N · 표시 M". 빈 결과: [emptyResult] (total > 0 && shown == 0).
 * - 카드: [badgeOf]·[badgeLabel]·[cardSubtitle]·[cardBadgePill].
 */
object LibraryUiModel {

    /** 검색어 입력을 반영하기 전에 기다리는 시간(ms). 빠른 연속 입력을 묶는다. */
    const val QUERY_DEBOUNCE_MILLIS = 220L

    /** `LibraryFilterState`의 검색어 상한과 같은 값. */
    const val MAX_QUERY_LENGTH = 200

    // ---------------------------------------------------------------- 검색어 입력 · 디바운스

    /**
     * 입력칸의 날것 문자열을 상태에 넣을 검색어로 다듬는다.
     * 비었거나 공백뿐이면 빈 문자열(검색 없음), 그 밖에는 앞뒤를 그대로 둔 채 최대 [MAX_QUERY_LENGTH]자까지.
     */
    fun sanitizeQuery(raw: String): String =
        if (raw.isBlank()) "" else raw.take(MAX_QUERY_LENGTH)

    /**
     * [previousQuery]가 적용된 상태에서 [newQuery]를 입력했을 때 반영을 기다린다.
     * - 비우기·공백뿐(즉시 지우기): 0ms
     * - 이미 같은 값(반영할 변화 없음): 0ms
     * - 그 밖의 입력 중: [QUERY_DEBOUNCE_MILLIS]ms
     */
    fun debounceMillis(previousQuery: String, newQuery: String): Long {
        val next = sanitizeQuery(newQuery)
        if (next.isEmpty()) return 0L
        if (sanitizeQuery(previousQuery) == next) return 0L
        return QUERY_DEBOUNCE_MILLIS
    }

    /** 이 입력이 기다린 뒤가 아니라 곧바로 반영되어야 하는지(비우기·공백뿐). */
    fun isImmediateQuery(newQuery: String): Boolean = sanitizeQuery(newQuery).isEmpty()

    /**
     * 디바운스가 끝난 뒤 입력 중이던 [input]을 상태에 반영할지 판단한다.
     *
     * - 기다리는 사이 필터 초기화·복원으로 적용 검색어가 바뀌었으면([appliedAtStart] != [appliedNow]):
     *   뒤늦은 값으로 덮어쓰지 않는다(false).
     * - 이미 상태에 반영된 검색어와 같으면(공백 정리 후): 부를 필요가 없다(false).
     * - 그 밖에는 true(정상 입력 반영·비우기).
     */
    fun shouldApplyDebouncedQuery(input: String, appliedAtStart: String, appliedNow: String): Boolean {
        if (appliedNow != appliedAtStart) return false
        val next = sanitizeQuery(input)
        return next != sanitizeQuery(appliedNow)
    }

    /**
     * 밖에서 필터 상태가 바뀌었을 때 검색 입력칸에 넣을 값.
     *
     * 적용 검색어가 바뀌었거나(복원·다른 곳의 변경), 활성 필터가 기본 상태로 초기화됐으면
     * 검색어가 이미 ""여도 입력칸을 적용 검색어로 맞춘다(뒤늦은 디바운스가 되살아나지 않게).
     * 그 밖에는 입력 중인 [input]을 그대로 둔다.
     */
    fun syncedQueryInput(
        input: String,
        appliedQuery: String,
        appliedQueryChanged: Boolean,
        resetToDefault: Boolean
    ): String = if (appliedQueryChanged || resetToDefault) sanitizeQuery(appliedQuery) else input

    // ---------------------------------------------------------------- 상태 ↔ 화면

    /** 상태의 검색어를 화면 입력칸에 그대로 보여 줄 값으로 꺼낸다. */
    fun displayQuery(state: LibraryFilterState): String = state.query

    /** [LibraryFilterState]를 항상 다듬어진 모양(검색어 빈 값 정리)으로 맞춘다. */
    fun normalize(state: LibraryFilterState): LibraryFilterState =
        state.copy(query = sanitizeQuery(state.query))

    /** 검색어를 바꾼 새 상태. 비우기·공백뿐이면 검색 없음이 된다. */
    fun withQuery(state: LibraryFilterState, rawQuery: String): LibraryFilterState =
        normalize(state.copy(query = rawQuery))

    /** 읽음 상태 필터를 바꾼 새 상태. */
    fun withReadFilter(state: LibraryFilterState, filter: LibraryReadFilter): LibraryFilterState =
        normalize(state.copy(readFilter = filter))

    /** 정렬을 바꾼 새 상태. */
    fun withSort(state: LibraryFilterState, sort: LibrarySort): LibraryFilterState =
        normalize(state.copy(sort = sort))

    /** 다운로드 완료만 보기 토글 값을 지정한 새 상태. */
    fun withDownloadedOnly(state: LibraryFilterState, enabled: Boolean): LibraryFilterState =
        normalize(state.copy(downloadedOnly = enabled))

    /** 즐겨찾기만 보기 토글 값을 지정한 새 상태. */
    fun withFavoritesOnly(state: LibraryFilterState, enabled: Boolean): LibraryFilterState =
        normalize(state.copy(favoritesOnly = enabled))

    /** 토글 칩 하나를 뒤집은 새 상태. */
    fun withToggle(state: LibraryFilterState, toggle: LibraryToggle): LibraryFilterState = when (toggle) {
        LibraryToggle.DOWNLOADED -> withDownloadedOnly(state, !state.downloadedOnly)
        LibraryToggle.FAVORITES -> withFavoritesOnly(state, !state.favoritesOnly)
    }

    /** 검색어·필터·정렬을 모두 기본값으로 되돌린 상태. */
    fun reset(): LibraryFilterState = LibraryFilterState.DEFAULT

    /** 기본값이 아닌 필터·검색·정렬이 걸려 있는지. */
    fun filterActive(state: LibraryFilterState): Boolean = !normalize(state).isDefault

    // ---------------------------------------------------------------- 칩 목록

    /** 읽음 상태 필터 칩 5개(전체·안 읽음·읽음·읽는 중·완결). */
    fun readFilterChips(state: LibraryFilterState): List<LibraryReadFilterChip> {
        val active = normalize(state).readFilter
        return LibraryReadFilter.entries.map { filter ->
            LibraryReadFilterChip(
                filter = filter,
                label = LibraryUiStrings.readFilterLabel(filter),
                selected = filter == active
            )
        }
    }

    /** 토글 칩 2개(다운로드 완료·즐겨찾기). */
    fun toggleChips(state: LibraryFilterState): List<LibraryToggleChip> {
        val normalized = normalize(state)
        return listOf(
            LibraryToggleChip(
                toggle = LibraryToggle.DOWNLOADED,
                label = LibraryUiStrings.toggleDownloaded,
                selected = normalized.downloadedOnly
            ),
            LibraryToggleChip(
                toggle = LibraryToggle.FAVORITES,
                label = LibraryUiStrings.toggleFavorites,
                selected = normalized.favoritesOnly
            )
        )
    }

    /** 정렬 선택 칩 2개(최근 읽은 순·제목 순). */
    fun sortChips(state: LibraryFilterState): List<LibrarySortChip> {
        val active = normalize(state).sort
        return LibrarySort.entries.map { sort ->
            LibrarySortChip(
                sort = sort,
                label = LibraryUiStrings.sortLabel(sort),
                selected = sort == active
            )
        }
    }

    // ---------------------------------------------------------------- 결과 요약 · 빈 결과

    /** 결과 건수 요약: "전체 N · 표시 M". 음수는 0으로 본다. */
    fun summary(total: Int, shown: Int): String =
        LibraryUiStrings.summary(total.coerceAtLeast(0), shown.coerceAtLeast(0))

    /**
     * 빈 결과 안내. 항목은 있지만 검색·필터로 모두 걸러졌을 때만 [LibraryEmptyResult.visible]가 true다.
     * (원래 목록이 비어 있을 때는 기존 보관함 빈 화면을 그대로 쓴다.)
     */
    fun emptyResult(total: Int, shown: Int): LibraryEmptyResult {
        val safeTotal = total.coerceAtLeast(0)
        val safeShown = shown.coerceAtLeast(0)
        return LibraryEmptyResult(
            visible = safeTotal > 0 && safeShown == 0,
            title = LibraryUiStrings.emptyResultTitle,
            body = LibraryUiStrings.emptyResultBody,
            resetLabel = LibraryUiStrings.resetFilters
        )
    }

    // ---------------------------------------------------------------- 목록 계산 (엔진 연동)

    /**
     * [items]에 [state]의 검색·필터·정렬을 적용한 화면 모델을 돌려준다.
     * 목록 계산은 전부 [LibraryQueryEngine.apply]에 맡기고, 여기서는 건수·요약·빈 결과만 덧붙인다.
     */
    fun query(items: List<LibraryItem>, state: LibraryFilterState): LibraryQueryResult {
        val normalized = normalize(state)
        val shown = LibraryQueryEngine.apply(items, normalized)
        val total = items.size
        return LibraryQueryResult(
            items = shown,
            total = total,
            shown = shown.size,
            summary = summary(total, shown.size),
            emptyResult = emptyResult(total, shown.size),
            filterActive = !normalized.isDefault
        )
    }

    // ---------------------------------------------------------------- 카드 표시

    /** 카드에 붙는 읽음 상태 배지. 완독 → 읽는 중 → 안 읽음 순으로 판정한다. */
    fun badgeOf(item: LibraryItem): LibraryBadge = when {
        item.isFinished -> LibraryBadge.FINISHED
        item.isInProgress -> LibraryBadge.IN_PROGRESS
        else -> LibraryBadge.UNREAD
    }

    /** 배지의 화면 문구. */
    fun badgeLabel(badge: LibraryBadge): String = when (badge) {
        LibraryBadge.FINISHED -> LibraryUiStrings.badgeFinished
        LibraryBadge.IN_PROGRESS -> LibraryUiStrings.badgeInProgress
        LibraryBadge.UNREAD -> LibraryUiStrings.badgeUnread
    }

    /** 항목의 배지 문구. */
    fun badgeLabel(item: LibraryItem): String = badgeLabel(badgeOf(item))

    /** 카드 부제: 배지 문구와 (있으면) 마지막으로 읽은 시각을 " · "로 잇는다. */
    fun cardSubtitle(item: LibraryItem, relativeTime: String = ""): String =
        listOf(badgeLabel(item), relativeTime.trim())
            .filter { it.isNotBlank() }
            .joinToString(" · ")

    /** 카드 위 알약 배지. 완독일 때만 붙이고 나머지는 null(부제에만 표시). */
    fun cardBadgePill(item: LibraryItem): String? =
        if (item.isFinished) badgeLabel(item) else null
}
