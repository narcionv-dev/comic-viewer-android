package com.kkabi.comicviewer.core.source

import com.kkabi.comicviewer.core.download.DownloadErrors

/**
 * 만화 사이트 한 곳을 알아보고, 회차 페이지에서 이미지 목록을 뽑는 규칙.
 *
 * 소설 쪽 [com.kkabi.comicviewer.core.NovelSiteSource]와 대칭인 구조다.
 * [com.kkabi.comicviewer.core.ComicExtractor]는 이 인터페이스만 보고 동작하므로,
 * 사이트별 규칙을 새로 추가해도 화면(ui)과 추출기 본체는 고치지 않는다.
 *
 * 구현체는 두 종류다.
 * - 전용 소스: [ManatokiComicSiteSource]처럼 그 사이트의 난독 속성·자리표시자를 아는 규칙
 * - 마지막 fallback: [GenericComicSiteSource] — 모든 주소를 받고, 여러 단계로 이미지를 찾는다
 *
 * 모든 함수는 네트워크를 타지 않는다(HTML 문자열과 주소만 받는다). 그래서 단위 테스트가 쉽다.
 */
interface ComicSiteSource {

    /** 소스 이름(`"manatoki"`, `"generic"`). 로그·저장 메타에 남는다. */
    val id: String

    /** 화면이나 로그에 보여 줄 이름. 기본값은 [id]. */
    val displayName: String get() = id

    /** [url]이 이 소스의 사이트인지. */
    fun canHandle(url: String): Boolean

    /**
     * 주소를 이 소스의 표준형으로 바꾼다(예: 게시판 주소 → 회차 주소).
     * 바꿀 것이 없으면 정리만 한 주소를 돌려준다.
     */
    fun resolve(url: String): String

    /**
     * [baseUrl] 회차 페이지의 HTML에서 이미지 목록을 뽑는다.
     *
     * - 주소는 모두 절대 주소다.
     * - 같은 그림은 한 번만 들어간다([dedupeKey] 기준).
     * - 순서는 페이지에 나온 순서다(만화는 순서가 곧 내용이다).
     * - 찾지 못하면 이미지가 빈 결과를 돌려준다(예외를 던지지 않는다).
     */
    fun extractPages(html: String, baseUrl: String): ComicPageExtraction

    /**
     * [imageUrl] 한 장을 받을 요청의 헤더를 만든다. [pageUrl]은 Referer로 쓴다.
     *
     * 대부분의 만화 사이트가 Referer·User-Agent가 없으면 이미지를 403으로 막기 때문에,
     * 다운로드 엔진은 이 값을 그대로 요청에 싣는다.
     */
    fun buildRequest(pageUrl: String, imageUrl: String = pageUrl): SiteRequest

    /** 같은 그림인지 판정하는 키(보통 캐시 방지 쿼리를 뺀 주소). */
    fun dedupeKey(url: String): String

    /**
     * 이 소스가 브라우저(WebView) 흐름을 필요로 할 수 있는지.
     *
     * 엔진은 응답 본문에서 [BrowserRequirement.challengeMarkers]가 보이면 자동으로 풀지 않고
     * `DownloadResult.NeedsBrowser`로 돌려준다(캡차 자동 우회 금지).
     */
    fun browserRequirement(): BrowserRequirement

    /** 이 사이트에서 이미지를 몇 장까지 동시에 받아도 되는지. */
    val maxConcurrent: Int get() = 4

    /** 이 사이트에서 1초에 몇 장까지 요청해도 되는지. 0이면 제한하지 않는다(엔진 기본값). */
    val maxPerSecond: Double get() = 0.0

    // ---------------------------------------------------------------- 다운로드 엔진 v2 계약(기본 구현 제공)

    /** `srcset` 후보 선택 전략(기본: 첫 후보). */
    val srcsetStrategy: SrcsetStrategy get() = SrcsetStrategy.FIRST

    /** `display:none`·`hidden` 안의 이미지를 뺄지(기본: 뺀다). */
    val excludeHiddenImages: Boolean get() = true

    /** 주소를 이 소스의 표준형으로 바꾼다([resolve]와 같은 규칙). */
    fun normalizeUrl(url: String): String = resolve(url)

    /** 주소에서 작품 ID를 뽑는다(모르면 null). */
    fun getWorkId(url: String): String? = ComicUrls.workId(url)

    /** 이 주소가 브라우저 흐름을 필요로 할 수 있는지. */
    fun requiresBrowser(url: String): Boolean = browserRequirement().mayNeedBrowser

    /**
     * 이 주소의 요청에만 쿠키를 보내도 되는 도메인 목록.
     *
     * 기본은 주소의 호스트 하나다. 모든 사이트에 쿠키를 무조건 보내지 않기 위해
     * 다운로드 엔진은 이 목록 + 요청 호스트에만 `Cookie` 헤더를 싣는다.
     */
    fun allowedCookieDomains(url: String): Set<String> = setOfNotNull(ComicUrls.host(url))

    /**
     * [url]이 작품·회차 목록 페이지일 때 회차 목록을 돌려준다.
     * 기본은 [url] 하나만 [Episode]로 감싸 돌려준다(정적 소스는 회차 목록을 모른다).
     */
    suspend fun getEpisodes(url: String, session: SourceSession): List<Episode> {
        val normalized = normalizeUrl(url)
        val id = ComicUrls.episodeId(normalized) ?: ComicUrls.dedupeKey(normalized)
        return listOf(Episode(id = id, title = "", url = normalized, number = null))
    }

    /**
     * [episode] 페이지를 [session]으로 받아 이미지 목록을 뽑는다.
     *
     * 페이지를 받은 뒤 [extractPages]로 추출한다. 차단 페이지면 [SourceResult.NeedsBrowser],
     * 이미지를 하나도 못 찾으면 [SourceResult.Failure]를 돌려준다(조용한 성공 금지).
     */
    suspend fun getPages(episode: Episode, session: SourceSession): SourceResult {
        val url = normalizeUrl(episode.url)
        val headers = buildRequest(url, url).headers
            .filterKeys { !it.equals("Referer", ignoreCase = true) }
        return when (val fetched = session.getPage(url, headers)) {
            is SourcePageResult.NeedsBrowser -> SourceResult.NeedsBrowser(
                reason = fetched.reason,
                host = fetched.host,
                url = fetched.url,
                statusCode = fetched.statusCode
            )

            is SourcePageResult.Failure -> SourceResult.Failure(fetched.error)
            is SourcePageResult.Ok -> {
                val page = fetched.page
                val extraction = extractPages(page.body, page.url)
                if (extraction.images.isEmpty()) {
                    SourceResult.Failure(
                        DownloadErrors.parse("이미지를 찾지 못했어요(0장): ${ComicUrls.dedupeKey(page.url)}")
                    )
                } else {
                    val title = extraction.title?.takeIf { it.isNotBlank() }
                    SourceResult.Success(
                        episode = episode.copy(
                            url = page.url,
                            title = title ?: episode.title
                        ),
                        pages = extraction.images,
                        title = title
                    )
                }
            }
        }
    }
}

/** 페이지 하나에서 뽑아낸 이미지 한 장. */
data class ComicPageImage(
    /** 절대 주소. */
    val url: String,
    /** 이 이미지를 뽑아낸 소스 이름. */
    val sourceId: String,
    /** 이미지 요청에 Referer로 보낼 회차 페이지 주소(소스가 정하면 그 값, 아니면 회차 주소). */
    val referer: String? = null
)

/** [ComicSiteSource.extractPages]의 결과. */
data class ComicPageExtraction(
    /** 이미지를 뽑아낸 소스 이름. */
    val sourceId: String,
    /** 소스가 페이지에서 알아낸 제목. 모르면 null(추출기가 페이지 제목을 쓴다). */
    val title: String? = null,
    /** 페이지 순서대로의 이미지 목록. */
    val images: List<ComicPageImage> = emptyList()
) {
    val isEmpty: Boolean get() = images.isEmpty()
}

/** 이미지 요청 하나(주소 + 헤더). */
data class SiteRequest(
    val url: String,
    val headers: Map<String, String> = emptyMap()
)

/**
 * 소스가 브라우저 흐름을 필요로 할 수 있는 정도.
 *
 * [challengeMarkers]는 응답 본문(앞부분)에서 찾을 문자열이다. 하나라도 보이면
 * 엔진은 그 요청을 실패로 처리하지 않고 [com.kkabi.comicviewer.core.download.DownloadResult.NeedsBrowser]로
 * 돌려주어, 화면(까바)이 「브라우저로 열기」를 띄울 수 있게 한다.
 */
data class BrowserRequirement(
    /** 브라우저 세션(쿠키)이 없으면 막힐 수 있는 사이트인지. */
    val mayNeedBrowser: Boolean = false,
    /** 로그·안내에 쓰는 짧은 이유. */
    val reason: String = "",
    /** 응답 본문에서 보이면 브라우저가 필요하다고 판단할 문자열(소문자 비교). */
    val challengeMarkers: List<String> = DEFAULT_CHALLENGE_MARKERS
) {
    companion object {
        /** Cloudflare·DDoS-GUARD 계열이 내는 차단 페이지의 표식. */
        val DEFAULT_CHALLENGE_MARKERS: List<String> = listOf(
            "cf-challenge",
            "cf_chl_",
            "challenge-platform",
            "challenge-stage",
            "cf-browser-verification",
            "just a moment",
            "checking your browser",
            "attention required",
            "ddos-guard",
            "captcha"
        )

        /** 브라우저가 필요 없을 수 있는 소스(기본값). */
        val NONE: BrowserRequirement = BrowserRequirement(false, "", emptyList())

        /** 흔한 차단 페이지를 감시하는 기본값. */
        val CLOUDFLARE_LIKE: BrowserRequirement =
            BrowserRequirement(true, "cloudflare_or_ddos_guard", DEFAULT_CHALLENGE_MARKERS)
    }
}
