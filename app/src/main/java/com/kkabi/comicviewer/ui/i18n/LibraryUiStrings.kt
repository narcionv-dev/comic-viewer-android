package com.kkabi.comicviewer.ui.i18n

import com.kkabi.comicviewer.core.library.LibraryReadFilter
import com.kkabi.comicviewer.core.library.LibrarySort

/**
 * P2-2 보관함 검색·필터·정렬 UI 문구 — 한국어 기준.
 *
 * [UiStrings]에 넣지 않은 이유: 그 데이터 클래스는 JVM 메서드 인자 한도(255)에 닿아 있어
 * 항목을 하나라도 더 넣으면 `ClassFormatError`가 난다([ReaderUiStrings]·[DigUiStrings]·[ShareStrings]·
 * [ApiSettingsStrings]·[BackupUiStrings]·[ErrorUiStrings]와 같은 이유). 그래서 보관함 검색창·
 * 읽음 상태 필터 칩·토글 칩·정렬 선택·결과 요약·빈 결과 안내 문구만 따로 둔다.
 */
object LibraryUiStrings {

    // ---- 검색창 ----
    const val searchPlaceholder = "제목·작가 검색"
    const val searchLabel = "보관함 검색"
    const val clearSearch = "검색어 지우기"

    // ---- 읽음 상태 필터 칩 ----
    const val readFilterAll = "전체"
    const val readFilterUnread = "안 읽음"
    const val readFilterRead = "읽음"
    const val readFilterInProgress = "읽는 중"
    const val readFilterFinished = "완결"

    // ---- 토글 칩 ----
    const val toggleDownloaded = "다운로드 완료"
    const val toggleFavorites = "즐겨찾기"

    // ---- 정렬 선택 ----
    const val sortRecentRead = "최근 읽은 순"
    const val sortTitleAsc = "제목 순"

    // ---- 결과 요약 · 빈 결과 ----
    const val summaryFormat = "전체 %d · 표시 %d"
    const val emptyResultTitle = "조건에 맞는 작품이 없어요"
    const val emptyResultBody = "검색어나 필터를 바꾸면 더 찾을 수 있어요."
    const val resetFilters = "필터 초기화"
    const val filtersReset = "필터를 초기화했어요"

    // ---- 카드 배지 ----
    const val badgeUnread = "안 읽음"
    const val badgeInProgress = "읽는 중"
    const val badgeFinished = "완독"

    // ---- 접근성(TalkBack) ----
    const val readFilterGroupDescription = "읽음 상태 필터"
    const val toggleGroupDescription = "다운로드·즐겨찾기 필터"
    const val sortGroupDescription = "정렬 방식"
    const val stateSelected = "선택됨"
    const val stateNotSelected = "선택 안 됨"
    const val emptyResultIconDescription = "검색 결과 없음"

    /** 읽음 상태 필터 칩 이름. */
    fun readFilterLabel(filter: LibraryReadFilter): String = when (filter) {
        LibraryReadFilter.ALL -> readFilterAll
        LibraryReadFilter.UNREAD -> readFilterUnread
        LibraryReadFilter.READ -> readFilterRead
        LibraryReadFilter.IN_PROGRESS -> readFilterInProgress
        LibraryReadFilter.FINISHED -> readFilterFinished
    }

    /** 정렬 선택 이름. */
    fun sortLabel(sort: LibrarySort): String = when (sort) {
        LibrarySort.RECENT_READ -> sortRecentRead
        LibrarySort.TITLE_ASC -> sortTitleAsc
    }

    /** 결과 건수 요약: "전체 N · 표시 M". */
    fun summary(total: Int, shown: Int): String = summaryFormat.format(total, shown)

    /** 칩의 화면 읽기용 선택 상태. */
    fun chipState(selected: Boolean): String = if (selected) stateSelected else stateNotSelected

    /** 필터 칩의 화면 읽기용 설명. */
    fun filterDescription(label: String): String = "필터: $label"

    /** 정렬 칩의 화면 읽기용 설명. */
    fun sortDescription(label: String): String = "정렬: $label"

    /** 필터 초기화 버튼의 화면 읽기용 설명. */
    fun resetDescription(count: Int): String =
        if (count > 0) "$resetFilters (${count}개 항목)" else resetFilters
}
