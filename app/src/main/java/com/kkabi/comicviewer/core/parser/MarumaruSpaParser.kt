package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 마루마루 SPA 파서(`id = "marumaru"`, 대상 `SITE` = `novel_site_origin`).
 *
 * - 회차 주소: `{SITE}/webtoon/{작품ID}/{회차ID}` (SPA, 처음 8장만 DOM에 있고 스크롤할수록 추가).
 * - 이미지: `https://{이미지서버}/webtoon/{작품ID}/{회차ID}/{해시}.webp` — 파일명이 해시라 URL 추측 불가,
 *   페이지가 받는 목록을 읽어야 한다.
 * - 순서(§2.1): **정적 HTML(임베드 데이터·지연 속성·이미지 주소) → API/JSON(페이지 스크립트가 부르는 경로가
 *   보일 때) → WebView 스크롤 DOM**([ParserContext.dom]). 이미지는 하나라도 얻은 첫 단계에서 멈춘다.
 * - 작품 목록·회차 목록은 아직 실측 확정되지 않아 `UNSUPPORTED_SITE`로 알린다(실행 가능한 척하지 않는다).
 */
class MarumaruSpaParser(
    private val origins: SiteOriginSource = ApiSettingsOrigins
) : SiteParser {

    override val id: String = SiteIds.MARUMARU
    override val displayName: String = "마루마루"
    override val siteTargetKey: String = SiteIds.TARGET_SITE

    fun currentOrigin(): String = origins.originFor(id).trimEnd('/')

    override fun canHandle(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        val origin = currentOrigin()
        val own = (origin.isNotEmpty() && SiteHttp.sameOrigin(origin, url)) ||
            MARUMARU_HOST.matches(parsed.host.lowercase())
        if (!own) return false
        val path = parsed.encodedPath
        if (path.isEmpty() || path == "/") return false
        if (path.startsWith("/api/")) return false
        // 소설 회차(`/novel/...`)는 기존 MarumaruNovelSource가 맡는다.
        if (path.startsWith("/novel/")) return false
        // 실측 회차 주소 형식: `{SITE}/webtoon/{작품ID}/{회차ID}`
        return WEBTOON_PATH.matches(path)
    }

    internal fun resolveUrl(url: String, origin: String): String = SiteHttp.rewriteOrigin(url, origin)

    override suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList> =
        ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = listUrl, causeCode = "WORKS_UNSUPPORTED"))

    override suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList> =
        ParseOutcome.Failure(
            ErrorClassifier.unsupportedSite(
                url = resolveUrl(workUrl, ctx.origin),
                causeCode = "EPISODES_UNSUPPORTED"
            )
        )

    override suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode> {
        val origin = ctx.origin.trimEnd('/')
        val resolved = resolveUrl(episodeUrl, origin)
        val prefix = MarumaruDomParser.imagePathPrefix(resolved)
        val ids = MarumaruDomParser.idsFromUrl(resolved)
        val workId = ids?.first
        val episodeId = ids?.second

        var lastError: ViewerError? = null
        var blockedError: ViewerError? = null
        var html: String? = null
        var pageTitle: String? = null
        var prevUrl: String? = null
        var nextUrl: String? = null
        var seriesTitle: String? = null

        // A단계: 정적 HTML(임베드 데이터·이미지 주소·범용 지연 속성)
        val pageOutcome = ctx.fetcher.get(resolved, accept = SiteHttp.ACCEPT_HTML)
        when (pageOutcome) {
            is FetchOutcome.Failure -> {
                lastError = pageOutcome.error
                if (pageOutcome.error.isBlocked || pageOutcome.error.suggestsBrowser ||
                    pageOutcome.error.category == ViewerErrorCategory.NOT_FOUND
                ) {
                    return ParseOutcome.Failure(pageOutcome.error)
                }
            }
            is FetchOutcome.Success -> {
                val body = pageOutcome.result.body
                html = body
                val htmlError = ErrorClassifier.classifyHtml(body, resolved, fallbackCauseCode = "NO_IMAGES")
                if (htmlError.isBlocked || htmlError.suggestsBrowser) {
                    return ParseOutcome.Failure(htmlError)
                }
                pageTitle = FamilyHtml.pageTitle(body)
                seriesTitle = FamilyHtml.metaContent(body, "og:novel:book_name", "og:novel:series_name", "book_name")
                val (prev, next) = FamilyHtml.prevNext(body, resolved)
                prevUrl = prev
                nextUrl = next

                val staticUrls = MarumaruDomParser.parseImageUrls(body, resolved, prefix)
                if (staticUrls.isNotEmpty()) {
                    return success(
                        resolved, prefix, ids, staticUrls, pageTitle, seriesTitle, prev, next,
                        stage = ExtractionStage.STATIC_HTML,
                        expectedCount = staticUrls.size,
                        countSource = CountSource.PAGE_DISPLAYED
                    )
                }

                // B단계: 페이지 스크립트가 부르는 API/JSON 경로가 보이면 응답에서 URL 배열을 읽는다.
                val endpoints = MarumaruDomParser.findApiEndpoints(body, resolved)
                for (endpoint in endpoints) {
                    when (val apiOutcome = ctx.fetcher.get(endpoint, accept = SiteHttp.ACCEPT_JSON)) {
                        is FetchOutcome.Success -> {
                            val apiBody = apiOutcome.result.body
                            val apiUrls = LinkedHashSet<String>()
                            apiUrls.addAll(MarumaruDomParser.parseImageUrls(apiBody, endpoint, prefix))
                            if (apiUrls.isEmpty()) {
                                apiUrls.addAll(MarumaruDomParser.parseJsonImageNames(apiBody, resolved, workId, episodeId))
                            }
                            val filtered = apiUrls.filter {
                                val path = it.toHttpUrlOrNull()?.encodedPath.orEmpty()
                                val under = if (prefix != null) path.startsWith(prefix) else Regex("""^/webtoon/\d+/\d+/""").containsMatchIn(path)
                                under && !com.kkabi.comicviewer.core.ComicExtractor.SKIP_PATTERNS.containsMatchIn(it)
                            }
                            if (filtered.isNotEmpty()) {
                                return success(
                                    resolved, prefix, ids, filtered, pageTitle, seriesTitle, prevUrl, nextUrl,
                                    stage = ExtractionStage.API_JSON,
                                    expectedCount = filtered.size,
                                    countSource = CountSource.API_COUNT
                                )
                            }
                        }
                        is FetchOutcome.Failure -> {
                            lastError = apiOutcome.error
                            if (apiOutcome.error.isBlocked || apiOutcome.error.suggestsBrowser) blockedError = apiOutcome.error
                        }
                    }
                }
                lastError = lastError ?: htmlError
            }
        }

        // C단계: 동적 WebView 스크롤 DOM(수집기가 있을 때만)
        val dom = ctx.dom
        if (dom != null && blockedError == null) {
            var domError: ViewerError? = null
            val request = DynamicCollectRequest(
                pageUrl = resolved,
                imagePathPrefix = prefix,
                expectedCount = null
            )
            when (val collected = dom.collect(request)) {
                is DynamicCollectResult.Collected -> {
                    val urls = MarumaruDomParser.filterImageUrls(collected.imageUrls, resolved, prefix)
                    if (urls.isNotEmpty()) {
                        return success(
                            resolved, prefix, ids, urls,
                            collected.title?.takeIf { it.isNotBlank() } ?: pageTitle,
                            seriesTitle, prevUrl, nextUrl,
                            stage = ExtractionStage.DYNAMIC_WEBVIEW,
                            expectedCount = collected.displayedCount.takeIf { it > 0 } ?: urls.size,
                            countSource = CountSource.PAGE_DISPLAYED
                        )
                    }
                    domError = ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "NO_IMAGES")
                }
                is DynamicCollectResult.Blocked -> return ParseOutcome.Failure(collected.error)
                is DynamicCollectResult.Failed -> domError = collected.error
                DynamicCollectResult.Cancelled -> domError = ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "CANCELLED")
            }
            if (domError != null) lastError = domError
        }

        val failure = blockedError ?: lastError ?: html?.let {
            ErrorClassifier.classifyHtml(it, resolved, fallbackCauseCode = "NO_IMAGES")
        } ?: ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "NO_IMAGES")
        return ParseOutcome.Failure(failure)
    }

    private fun success(
        pageUrl: String,
        prefix: String?,
        ids: Pair<String, String>?,
        urls: List<String>,
        title: String?,
        seriesTitle: String?,
        prevUrl: String?,
        nextUrl: String?,
        stage: ExtractionStage,
        expectedCount: Int?,
        countSource: CountSource
    ): ParseOutcome.Success<ExtractedEpisode> {
        val images = urls.take(MarumaruDomParser.MAX_IMAGES).mapIndexed { index, url ->
            DigImage(
                index = index,
                url = url,
                cdnHost = SiteHttp.hostOf(url),
                referer = null
            )
        }
        return ParseOutcome.Success(
            ExtractedEpisode(
                pageUrl = pageUrl,
                title = title?.takeIf { it.isNotBlank() },
                workId = ids?.first,
                episodeId = ids?.second,
                images = images,
                expectedCount = expectedCount,
                expectedCountSource = countSource,
                prevUrl = prevUrl,
                nextUrl = nextUrl,
                cdnHosts = images.mapNotNull { it.cdnHost }.distinct(),
                seriesTitle = seriesTitle?.takeIf { it.isNotBlank() },
                seriesKey = ids?.first?.let { workId ->
                    SiteHttp.originOf(pageUrl)?.let { "$it/webtoon/$workId" }
                }
            ),
            stage
        )
    }

    companion object {
        private val MARUMARU_HOST = Regex("""^marumaru\d{1,8}\.com$""")
        private val WEBTOON_PATH = Regex("""^/webtoon/[0-9]{1,20}/[0-9]{1,20}/?$""")
    }
}

/** [BrowserChallenge]를 [ViewerError]만으로 만들 때 쓰는 보수적 기본값(호스트만 남긴다). */
internal fun browserChallengeFor(url: String, error: ViewerError, retryToken: String = "br-${System.nanoTime().toString(16)}"): BrowserChallenge {
    val host = error.host ?: SiteHttp.hostOf(url).orEmpty()
    val reason = when (error.causeCode?.lowercase()) {
        "captcha" -> "captcha"
        "ddos_guard" -> "ddos_guard"
        "login_required" -> "login"
        else -> "cloudflare"
    }
    return BrowserChallenge(chapterUrl = url, imageUrl = url, host = host, reason = reason, retryToken = retryToken)
}
