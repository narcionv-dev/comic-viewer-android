package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * kmana 파서(`id = "kmana"`, 대상 `K` = `comic_k_page_origin`).
 *
 * 2026-12-21 `https://kmana10.net/detail/1/252` 실측:
 * - 페이지가 `/js/config.js`(`dnsSrc`·`dnsSrc2`·`dnsSrc3`)와 `/webtoon/myJs/detail.js`를 불러온다.
 * - `detail.js`의 `dealSrc(url, folder, folder2)`가 이미지 주소를 조립하고, 오류 시 `dnsSrc2 → dnsSrc3`로 폴백한다.
 * - 회차 페이지 HTML에 `const id / parentId / parentTitle / folder / folder2 / urls / toonTitle`이 심겨 있다.
 *   (`/api/detail/...` 같은 JSON 경로는 실측에 없음 → 확인 전까지 API 경로를 하드코딩하지 않는다.)
 *
 * 그래서 쿡마나와 같은 계열이지만 순서가 다르다: **정적 HTML(임베드 스크립트) → 동적 WebView**.
 */
class KmanaSiteParser(
    private val origins: SiteOriginSource = ApiSettingsOrigins,
    private val registry: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default()
) : SiteParser {

    override val id: String = SiteIds.KMANA
    override val displayName: String = "kmana"
    override val siteTargetKey: String = SiteIds.TARGET_K

    fun currentOrigin(): String = origins.originFor(id).trimEnd('/')

    override fun canHandle(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        if (!isComicPageHost(url, currentOrigin(), "kmana10.net", "www.kmana10.net")) return false
        return EPISODE_PATH.matches(parsed.encodedPath)
    }

    internal fun resolveUrl(url: String, origin: String): String = SiteHttp.rewriteOrigin(url, origin)

    override suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList> =
        ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = listUrl, causeCode = "WORKS_UNSUPPORTED"))

    override suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList> {
        val origin = ctx.origin.trimEnd('/')
        val resolved = resolveUrl(workUrl, origin)
        val segments = pathSegments(resolved)
        val workId: String
        val pageUrl: String
        when {
            segments.size >= 3 && segments[0] == "detail" -> {
                workId = segments[1]
                pageUrl = "$origin/episode/$workId/1/1"
            }
            segments.size >= 2 && segments[0] == "episode" -> {
                workId = segments[1]
                pageUrl = resolved
            }
            else -> return ParseOutcome.Failure(
                ErrorClassifier.unsupportedSite(url = resolved, causeCode = "WORK_ID_MISSING")
            )
        }
        if (workId.isEmpty() || !workId.all { it.isDigit() }) {
            return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = resolved, causeCode = "WORK_ID_MISSING"))
        }
        val outcome = ctx.fetcher.get(pageUrl, accept = SiteHttp.ACCEPT_HTML)
        val html = when (outcome) {
            is FetchOutcome.Failure -> return ParseOutcome.Failure(outcome.error)
            is FetchOutcome.Success -> outcome.result.body
        }
        val links = FamilyHtml.links(html, pageUrl)
        val episodes = LinkedHashMap<String, SiteEpisodeItem>()
        for ((link, text) in links) {
            val parsed = link.toHttpUrlOrNull() ?: continue
            val parts = parsed.pathSegments.filter { it.isNotEmpty() }
            if (parts.size != 3 || parts[0] != "detail" || parts[1] != workId) continue
            val episodeId = parts[2]
            if (episodeId.isEmpty() || !episodeId.all { it.isDigit() }) continue
            val title = text.ifBlank { "${episodeId}화" }
            episodes.putIfAbsent(
                episodeId,
                SiteEpisodeItem(
                    id = episodeId,
                    title = title,
                    url = "$origin/detail/$workId/$episodeId",
                    number = NUMBER_AT_END.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                )
            )
        }
        if (episodes.isEmpty()) {
            return ParseOutcome.Failure(
                ErrorClassifier.classifyHtml(html, pageUrl, fallbackCauseCode = "EMPTY_EPISODE_LIST")
            )
        }
        return ParseOutcome.Success(
            EpisodeList(
                siteId = id,
                workId = workId,
                title = FamilyHtml.pageTitle(html),
                episodes = episodes.values.toList()
            ),
            ExtractionStage.STATIC_HTML
        )
    }

    override suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode> {
        val origin = ctx.origin.trimEnd('/')
        val resolved = resolveUrl(episodeUrl, origin)
        val segments = pathSegments(resolved)
        if (segments.size < 3 || (segments[0] != "detail" && segments[0] != "episode")) {
            return ParseOutcome.Failure(
                ErrorClassifier.unsupportedSite(url = resolved, causeCode = "INVALID_EPISODE_URL")
            )
        }
        val workId = segments[1]
        val episodeId = segments[2]
        if (workId.isEmpty() || !workId.all { it.isDigit() } || episodeId.isEmpty() || !episodeId.all { it.isDigit() }) {
            return ParseOutcome.Failure(
                ErrorClassifier.unsupportedSite(url = resolved, causeCode = "INVALID_EPISODE_URL")
            )
        }

        var lastError: ViewerError? = null
        var retryableError: ViewerError? = null
        var blockedError: ViewerError? = null
        var configError: ViewerError? = null
        var config: ConfigJs? = null
        var configTried = false

        suspend fun ensureConfig(): ConfigJs? {
            if (config != null) return config
            if (!configTried) {
                configTried = true
                try {
                    config = ctx.configCache.loadOrThrow(ctx)
                } catch (failure: SiteParserFailure) {
                    configError = failure.error
                }
            }
            return config
        }

        // 1단계: 정적 HTML — 회차 페이지에 심긴 스크립트 변수 + config.js 의 dealSrc 조립
        val pageOutcome = ctx.fetcher.get(resolved, accept = SiteHttp.ACCEPT_HTML)
        when (pageOutcome) {
            is FetchOutcome.Failure -> {
                lastError = pageOutcome.error
                if (pageOutcome.error.retryable) retryableError = pageOutcome.error
                if (pageOutcome.error.isBlocked || pageOutcome.error.suggestsBrowser) {
                    return ParseOutcome.Failure(pageOutcome.error)
                }
            }
            is FetchOutcome.Success -> {
                val html = pageOutcome.result.body
                val vars = FamilyHtml.scriptVars(html)
                val urls = vars["urls"]
                if (urls.isNotBlank()) {
                    val cfg = ensureConfig()
                    if (cfg == null) {
                        // 회차 페이지가 urls를 심어 뒀는데 config.js를 못 읽으면 범용 <img> 폴백으로 넘어가지 않는다.
                        return ParseOutcome.Failure(
                            configError ?: ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "CONFIG_MISSING")
                        )
                    }
                    val parentId = vars["parentId"].ifBlank { workId }
                    val id = vars["id"].ifBlank { episodeId }
                    val built = try {
                        KmanaUrlBuilder.build(
                            urlsRaw = urls,
                            folder = if (vars.has("folder")) vars["folder"] else "",
                            folder2 = if (vars.has("folder2")) vars["folder2"] else "",
                            parentId = parentId,
                            id = id,
                            config = cfg
                        )
                    } catch (failure: SiteParserFailure) {
                        configError = failure.error
                        emptyList()
                    }
                    if (built.isNotEmpty()) {
                        val title = vars["toonTitle"].ifBlank { FamilyHtml.pageTitle(html).orEmpty() }
                        val series = vars["parentTitle"].ifBlank {
                            FamilyHtml.metaContent(html, "og:novel:book_name", "og:novel:series_name").orEmpty()
                        }
                        val (prevId, nextId) = routeSwitchIds(html)
                        val (linkPrev, linkNext) = FamilyHtml.prevNext(html, resolved)
                        val prevUrl = prevId?.let { "$origin/detail/$parentId/$it" } ?: linkPrev
                        val nextUrl = nextId?.let { "$origin/detail/$parentId/$it" } ?: linkNext
                        val hosts = (built.mapNotNull { it.cdnHost } + built.mapNotNull { it.fallbackCdnHost }).distinct()
                        return ParseOutcome.Success(
                            ExtractedEpisode(
                                pageUrl = resolved,
                                title = title.takeIf { it.isNotBlank() },
                                workId = parentId,
                                episodeId = id,
                                images = built,
                                expectedCount = built.size,
                                expectedCountSource = CountSource.PAGE_DISPLAYED,
                                prevUrl = prevUrl,
                                nextUrl = nextUrl,
                                cdnHosts = hosts,
                                seriesTitle = series.takeIf { it.isNotBlank() },
                                seriesKey = "$origin/detail/$parentId"
                            ),
                            ExtractionStage.STATIC_HTML
                        )
                    }
                    return ParseOutcome.Failure(
                        configError ?: ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "NO_IMAGES")
                    )
                }
                // 임베드 스크립트가 없으면 범용 <img> 규칙 — 단, 설정된 CDN의 실제 만화 경로만 채택한다.
                val staticUrls = FamilyHtml.staticImages(html, resolved, registry, ensureConfig())
                if (staticUrls.isNotEmpty()) {
                    val images = staticUrls.take(CookManaUrlBuilder.MAX_IMAGES).mapIndexed { index, url ->
                        DigImage(index = index, url = url, cdnHost = SiteHttp.hostOf(url), referer = resolved)
                    }
                    val (prev, next) = FamilyHtml.prevNext(html, resolved)
                    return ParseOutcome.Success(
                        ExtractedEpisode(
                            pageUrl = resolved,
                            title = (vars["toonTitle"].ifBlank { FamilyHtml.pageTitle(html).orEmpty() }).takeIf { it.isNotBlank() },
                            workId = vars["parentId"].ifBlank { workId },
                            episodeId = vars["id"].ifBlank { episodeId },
                            images = images,
                            expectedCount = images.size,
                            expectedCountSource = CountSource.PAGE_DISPLAYED,
                            prevUrl = prev,
                            nextUrl = next,
                            cdnHosts = images.mapNotNull { it.cdnHost }.distinct(),
                            seriesTitle = vars["parentTitle"].ifBlank {
                                FamilyHtml.metaContent(html, "og:novel:book_name", "og:novel:series_name").orEmpty()
                            }.takeIf { it.isNotBlank() },
                            seriesKey = "$origin/detail/${vars["parentId"].ifBlank { workId }}"
                        ),
                        ExtractionStage.STATIC_HTML
                    )
                }
                val htmlError = ErrorClassifier.classifyHtml(html, resolved, fallbackCauseCode = "NO_IMAGES")
                if (htmlError.isBlocked || htmlError.suggestsBrowser) blockedError = htmlError
                lastError = htmlError
            }
        }

        // 2단계: 동적 WebView 스크롤 DOM(수집기가 있을 때만)
        val dom = ctx.dom
        if (dom != null && blockedError == null) {
            var domError: ViewerError? = null
            val request = DynamicCollectRequest(pageUrl = resolved, imagePathPrefix = null, expectedCount = null)
            when (val collected = dom.collect(request)) {
                is DynamicCollectResult.Collected -> {
                    val urls = FamilyHtml.filterImageUrls(collected.imageUrls, resolved)
                    if (urls.isNotEmpty()) {
                        val images = urls.take(CookManaUrlBuilder.MAX_IMAGES).mapIndexed { index, url ->
                            DigImage(index = index, url = url, cdnHost = SiteHttp.hostOf(url), referer = resolved)
                        }
                        return ParseOutcome.Success(
                            ExtractedEpisode(
                                pageUrl = resolved,
                                title = collected.title?.takeIf { it.isNotBlank() },
                                workId = workId,
                                episodeId = episodeId,
                                images = images,
                                expectedCount = collected.displayedCount.takeIf { it > 0 } ?: images.size,
                                expectedCountSource = CountSource.PAGE_DISPLAYED,
                                cdnHosts = images.mapNotNull { it.cdnHost }.distinct(),
                                seriesKey = "$origin/detail/$workId"
                            ),
                            ExtractionStage.DYNAMIC_WEBVIEW
                        )
                    }
                    domError = ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "NO_IMAGES")
                }
                is DynamicCollectResult.Blocked -> return ParseOutcome.Failure(collected.error)
                is DynamicCollectResult.Failed -> domError = collected.error
                DynamicCollectResult.Cancelled -> domError = ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "CANCELLED")
            }
            if (domError != null) {
                lastError = domError
                if (domError.retryable) retryableError = domError
            }
        }

        val failure = blockedError ?: configError ?: retryableError ?: lastError
            ?: ErrorClassifier.parseOrEmpty(url = resolved, causeCode = "NO_IMAGES")
        return ParseOutcome.Failure(failure)
    }

    private fun pathSegments(url: String): List<String> =
        url.toHttpUrlOrNull()?.pathSegments?.filter { it.isNotEmpty() }.orEmpty()

    private fun routeSwitchIds(html: String): Pair<String?, String?> {
        val prev = DETAIL_PREV.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: DETAIL_PREV_REVERSED.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        val next = DETAIL_NEXT.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: DETAIL_NEXT_REVERSED.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        return prev to next
    }

    companion object {
        private val EPISODE_PATH = Regex(
            """^/(detail/[0-9]{1,20}/[0-9]{1,20}|episode/[0-9]{1,20}/[0-9]{1,20}(/[0-9]{1,20})?)/?$"""
        )
        private val NUMBER_AT_END = Regex("""(\d+)\s*화\s*$""")

        private val DETAIL_PREV = Regex(
            """<a[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bprev\b[^"]*"[^>]*data-id="([^"]*)"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_PREV_REVERSED = Regex(
            """<a[^>]*data-id="([^"]*)"[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bprev\b[^"]*"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_NEXT = Regex(
            """<a[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bnext\b[^"]*"[^>]*data-id="([^"]*)"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_NEXT_REVERSED = Regex(
            """<a[^>]*data-id="([^"]*)"[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bnext\b[^"]*"""",
            RegexOption.IGNORE_CASE
        )
    }
}
