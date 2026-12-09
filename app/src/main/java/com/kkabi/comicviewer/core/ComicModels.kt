package com.kkabi.comicviewer.core

/**
 * 한 장의 만화 이미지.
 *
 * [referer]는 이미지를 받을 때 함께 보내야 하는 페이지 주소다.
 * 많은 만화 사이트가 Referer가 없으면 이미지를 403으로 막기 때문에,
 * 이미지 요청마다 이 값을 헤더로 넣어야 한다.
 */
data class ComicImage(
    val url: String,
    val referer: String
)

/**
 * 한 화(챕터)의 정보와 이미지 목록.
 *
 * [url]은 리다이렉트까지 끝난 실제 주소이고, 이어보기 위치를 저장할 때의 키로 쓴다.
 * [prevUrl], [nextUrl]은 페이지에서 찾지 못하면 null이다.
 *
 * [seriesTitle], [seriesKey]는 이 화가 속한 작품이다. 페이지에서 작품명을 찾지 못하면 null이고,
 * 그때는 [SeriesInfo]가 제목·주소로 짐작한다(저장본의 "저장됨" 탭 폴더 묶기에 쓴다).
 * 기본값이 null이라 예전 화(필드를 모르는 저장본)도 그대로 읽힌다.
 */
data class ComicChapter(
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val images: List<ComicImage> = emptyList(),
    val seriesTitle: String? = null,
    val seriesKey: String? = null
) {
    val pageCount: Int get() = images.size
    val hasPrev: Boolean get() = !prevUrl.isNullOrBlank()
    val hasNext: Boolean get() = !nextUrl.isNullOrBlank()

    /** 이 화가 속한 작품(없으면 제목·주소로 짐작한 값). */
    fun series(): SeriesRef = SeriesInfo.resolve(title, url, seriesTitle, seriesKey)
}
