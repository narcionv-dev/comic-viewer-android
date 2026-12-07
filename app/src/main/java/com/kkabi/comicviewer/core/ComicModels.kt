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
 */
data class ComicChapter(
    val title: String,
    val url: String,
    val prevUrl: String? = null,
    val nextUrl: String? = null,
    val images: List<ComicImage> = emptyList()
) {
    val pageCount: Int get() = images.size
    val hasPrev: Boolean get() = !prevUrl.isNullOrBlank()
    val hasNext: Boolean get() = !nextUrl.isNullOrBlank()
}
