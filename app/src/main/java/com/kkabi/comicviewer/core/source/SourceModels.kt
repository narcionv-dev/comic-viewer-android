package com.kkabi.comicviewer.core.source

import com.kkabi.comicviewer.core.download.DownloadError

/**
 * 회차 하나.
 *
 * @property id 회차 식별자(주소에서 뽑은 번호·해시).
 * @property title 회차 제목(모르면 빈 문자열).
 * @property url 회차 페이지의 정규화된 주소.
 * @property number 1부터 세는 회차 번호(목록에서 알 수 있으면).
 */
data class Episode(
    val id: String,
    val title: String,
    val url: String,
    val number: Int? = null
)

/** 페이지 하나를 가져온 결과. */
data class PageResponse(
    val url: String,
    val statusCode: Int,
    val contentType: String?,
    val body: String,
    val headers: Map<String, String> = emptyMap()
)

/** 페이지 요청의 결과(성공·브라우저 필요·실패). */
sealed interface SourcePageResult {
    data class Ok(val page: PageResponse) : SourcePageResult
    data class NeedsBrowser(
        val reason: String,
        val host: String,
        val url: String,
        val statusCode: Int? = null
    ) : SourcePageResult

    data class Failure(val error: DownloadError) : SourcePageResult
}

/**
 * 회차 페이지를 읽는 세션(쿠키·User-Agent 포함).
 *
 * 소스([ComicSiteSource])는 HTML 문자열만 다루고 네트워크를 모른다. 페이지 한 장을 가져오는 일은
 * [SourceSession]이 맡는다. 앱은 [com.kkabi.comicviewer.core.download.OkHttpSourceSession]을,
 * 테스트는 가짜 세션을 넣는다.
 */
interface SourceSession {
    suspend fun getPage(url: String, headers: Map<String, String> = emptyMap()): SourcePageResult
}

/** 회차 이미지 목록 추출 결과. */
sealed interface SourceResult {
    /** 이미지 목록을 얻었다(비어 있으면 실패로 돌려준다 — 조용한 성공 금지). */
    data class Success(
        val episode: Episode,
        val pages: List<ComicPageImage>,
        val title: String? = null
    ) : SourceResult

    /** 사람이 브라우저에서 한 번 통과해야 한다(자동 재시도 금지). */
    data class NeedsBrowser(
        val reason: String,
        val host: String,
        val url: String,
        val statusCode: Int? = null
    ) : SourceResult

    /** 실패(원인 분류 포함). */
    data class Failure(val error: DownloadError) : SourceResult
}
