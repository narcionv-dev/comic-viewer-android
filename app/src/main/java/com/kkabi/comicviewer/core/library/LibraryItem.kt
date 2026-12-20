package com.kkabi.comicviewer.core.library

/**
 * 보관함 검색·필터·정렬(P2-2)이 다루는 **작품 한 항목**.
 *
 * 앱이 실제로 저장하는 자료를 한 모양으로 합친 것이다.
 * - [url]·[title]·[addedAtMillis] ← [com.kkabi.comicviewer.core.FavoritesStore.LibraryEntry] / `Favorite`
 * - [finished]·[lastReadAtMillis] ← 보관함 항목의 완독 여부·마지막으로 읽은 시각
 * - [readCount]·[totalCount] ← 이어보기 최근 기록([com.kkabi.comicviewer.core.ReaderPositionStore.RecentChapter])의
 *   현재 위치(`index`)와 전체 장 수(`total`)
 * - [isDownloaded] ← 오프라인 저장본([com.kkabi.comicviewer.core.DownloadedChapterSummary])
 * - [isFavorite] ← 즐겨찾기([com.kkabi.comicviewer.core.FavoritesStore.Favorite])
 * - [author]·[tags]·[source] ← 사이트/작품 정보(없으면 작가·태그는 빈 값, [source]는 주소의 호스트)
 *
 * 읽음 상태 규칙(검색 엔진 [LibraryQueryEngine]과 [LibraryReadFilter]가 함께 쓴다):
 * - **시작함**(`isStarted`): [readCount] > 0 이거나, [lastReadAtMillis] > 0 이거나, [finished]가 true.
 * - **완독**(`isFinished`): [finished]가 true 이거나, [totalCount] > 0 이고 [readCount] >= [totalCount].
 * - **읽는 중**(`isInProgress`): 시작했지만 완독하지는 않음.
 *
 * 순수 Kotlin 값이라 안드로이드 API를 타지 않으며, 단위 테스트에서 그대로 만든다.
 */
data class LibraryItem(
    /** 작품(항목) 주소. 저장소들이 쓰는 키와 같다. */
    val url: String,
    /** 화면에 보여 줄 제목. */
    val title: String,
    /** 작가 이름. 저장소에 없는 경우가 많아 기본은 빈 문자열이다. */
    val author: String = "",
    /** 즐겨찾기에 담겨 있는지. */
    val isFavorite: Boolean = false,
    /** 오프라인 저장본이 있는지. */
    val isDownloaded: Boolean = false,
    /** 읽은 수(진행 수). 이어보기 기록의 `index`(0부터)에서 온다. */
    val readCount: Int = 0,
    /** 전체 수(전체 장 수). 이어보기 기록의 `total`에서 온다. 0이면 모름. */
    val totalCount: Int = 0,
    /** 마지막으로 읽은 시각(밀리초). 0이면 읽은 적 없음. */
    val lastReadAtMillis: Long = 0L,
    /** 보관함·즐겨찾기·저장본에 처음 담긴 시각(밀리초). */
    val addedAtMillis: Long = 0L,
    /** 작품에 붙은 태그(없으면 빈 목록). */
    val tags: List<String> = emptyList(),
    /** 사이트 호스트(예: `cookmana.com`). 없으면 빈 문자열. */
    val source: String = "",
    /** 완독 표시(보관함 항목의 `finished`). */
    val finished: Boolean = false
) {
    /** 항목 식별자. [url]과 같다. */
    val id: String get() = url

    /** 한 번이라도 읽기 시작했는지. */
    val isStarted: Boolean get() = readCount > 0 || lastReadAtMillis > 0L || finished

    /** 읽은 적 있는지([isStarted]와 같다). */
    val isRead: Boolean get() = isStarted

    /** 완독했는지. 완독 표시가 있거나 [totalCount] > 0 이고 [readCount] >= [totalCount]. */
    val isFinished: Boolean get() = finished || (totalCount > 0 && readCount >= totalCount)

    /** 읽는 중인지(시작했고 완독하지 않음). */
    val isInProgress: Boolean get() = isStarted && !isFinished

    /** 진행률(0~100). 완독이면 100, 전체 수를 모르면 0. */
    val progressPercent: Int
        get() = when {
            isFinished -> 100
            totalCount > 0 && readCount > 0 -> ((readCount.toLong() * 100L) / totalCount).toInt().coerceIn(0, 100)
            else -> 0
        }

    /** 정렬·표시에 쓰는 제목. 비어 있으면 주소로 대신한다. */
    internal val displayTitle: String
        get() = title.trim().ifBlank { url.trim() }
}
