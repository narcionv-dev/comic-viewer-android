package com.kkabi.comicviewer.core

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 웹소설 한 화(회차)의 정보와 본문.
 *
 * [url]은 리다이렉트까지 끝난 실제 주소이고, 저장·이어보기의 키로 쓴다.
 * [prevUrl], [nextUrl]은 페이지에서 찾지 못하면 null이다.
 * [seriesTitle]은 페이지에서 찾은 작품명이고, 찾지 못하면 null(그때는 [NovelStore]가 제목·주소로 짐작한다).
 *
 * [paragraphs]는 화면에 그대로 보여 줄 문단 목록이다. 광고·메뉴·댓글·추천 영역은 걷어 낸 뒤의
 * 문단만 담고, 각 문단의 앞뒤 공백은 지우고 줄바꿈은 없앤 한 줄짜리 문자열이다.
 */
data class NovelChapter(
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val seriesTitle: String? = null,
    val paragraphs: List<String> = emptyList()
) {
    /** 이 화의 문단 수. */
    val paragraphCount: Int get() = paragraphs.size

    /** 본문 전체 글자 수(공백 포함). */
    val charCount: Int get() = paragraphs.sumOf { it.length }

    val hasPrev: Boolean get() = !prevUrl.isNullOrBlank()
    val hasNext: Boolean get() = !nextUrl.isNullOrBlank()

    /** 본문만 이어 붙인 문자열. 문단 사이는 빈 줄(`\r\n\r\n`)로 띄운다. */
    fun bodyText(): String = paragraphs.joinToString("\r\n\r\n")

    /** 이 화가 속한 작품(페이지에서 찾은 작품명이 없으면 제목·주소로 짐작한 값). */
    fun series(): SeriesRef = SeriesRef(
        key = NovelStore.seriesKeyOf(url),
        title = novelSeriesTitle(title, url, seriesTitle)
    )
}

/**
 * 소설 화 하나의 작품명을 정한다.
 *
 * 페이지에서 찾은 작품명([seriesTitle]) → 화 제목에서 뗀 작품명 → 주소의 마지막 글자 조각 → 호스트 순서다.
 * 주소 조각이 `novel`·`viewer`처럼 작품을 가리키지 않는 말이면 호스트를 쓴다(작품명 대신 "novel"이 보이지 않게).
 */
internal fun novelSeriesTitle(title: String, url: String, seriesTitle: String? = null): String {
    seriesTitle?.trim()?.takeIf { it.isNotEmpty() }?.let { return it.take(80) }
    SeriesInfo.titleFromChapterTitle(title)?.let { return it.take(80) }
    val fromUrl = SeriesInfo.titleFromUrl(url)?.trim()?.takeIf { it.isNotEmpty() }
    if (fromUrl != null && fromUrl.lowercase() !in GENERIC_URL_SEGMENTS) return fromUrl.take(80)
    val host = url.trim().toHttpUrlOrNull()?.host?.lowercase()?.removePrefix("www.")
    return (host ?: fromUrl ?: NovelStore.seriesKeyOf(url)).take(80)
}

/** 작품명으로 쓰면 안 되는 주소 조각(사이트의 화면 이름). */
private val GENERIC_URL_SEGMENTS = setOf(
    "novel", "novels", "viewer", "read", "reader", "list", "series", "book", "books",
    "content", "contents", "detail", "episode", "view", "chapter", "story", "main", "home"
)

/**
 * 저장해 둔 화 하나의 요약. 보관함에서 작품 폴더를 펼쳤을 때 회차 목록으로 보여 준다.
 *
 * [number]는 제목에서 뽑은 회차 번호다(없으면 null). 목록을 순서대로 늘어놓는 데 쓴다.
 */
data class NovelChapterSummary(
    val url: String,
    val title: String,
    val paragraphCount: Int,
    val charCount: Int,
    val savedAtMillis: Long,
    val number: Int? = null
) {
    /** 화면에 보여 줄 짧은 글자 수 표시(`1,234자`). */
    fun charCountLabel(): String = "%,d자".format(charCount)
}

/**
 * 저장해 둔 작품 하나(작품별 폴더). 보관함 화면은 [NovelStore.library]로 이 목록을 받는다.
 *
 * [chapters]는 회차 순서대로(앞 화부터) 정리한 목록이고, [lastSavedAtMillis]는 폴더에서
 * 가장 최근에 저장한 시각이다.
 */
data class NovelSeries(
    val key: String,
    val title: String,
    val chapters: List<NovelChapterSummary>,
    val lastSavedAtMillis: Long
) {
    /** 저장한 화 수. */
    val chapterCount: Int get() = chapters.size

    /** 폴더 전체 글자 수. */
    val charCount: Int get() = chapters.sumOf { it.charCount }

    /** 화면에 보여 줄 회차 수 표시(`12화`). */
    fun chapterCountLabel(): String = "${chapterCount}화"
}
