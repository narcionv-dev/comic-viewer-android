package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 쿡마나 파서(`id = "cookmana"`, 대상 `COOK` = `comic_cook_page_origin`).
 *
 * - 회차 주소: `{COOK}/detail/{회차ID}` · `{COOK}/episode/{회차ID}` (`/(detail|episode)/[0-9]{1,20}/?`).
 * - 1순위 API/JSON: `GET {COOK}/api/detail/{회차ID}` → `data.urls` · `data.folder3` + `{COOK}/js/config.js` `dnsSrc2`
 *   조합 `{dnsSrc2}kr{folder3}/{파일명}` (실측 확인, Referer·쿠키 불필요).
 * - 2순위 정적 HTML: 회차 페이지의 임베드 스크립트(`const urls`, `folder3`/`folder2`/`folder`/`parentId`/`id`)와
 *   범용 `<img>` 규칙.
 * - 3순위 동적 WebView: [ParserContext.dom]이 넘어왔을 때만.
 *
 * 모든 주소는 호출 시점의 [ParserContext.origin]을 쓴다(도메인 하드코딩 없음).
 */
class CookManaSiteParser(
    private val origins: SiteOriginSource = ApiSettingsOrigins,
    private val registry: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default()
) : SiteParser {

    override val id: String = SiteIds.COOKMANA
    override val displayName: String = "쿡마나"
    override val siteTargetKey: String = SiteIds.TARGET_COOK

    /** 지금 설정된 쿡마나 origin(호출 시점 읽기). */
    fun currentOrigin(): String = origins.originFor(id).trimEnd('/')

    override fun canHandle(url: String): Boolean {
        val parsed = url.trim().toHttpUrlOrNull() ?: return false
        if (parsed.scheme != "http" && parsed.scheme != "https") return false
        if (!isOwnHost(url)) return false
        return EPISODE_PATH.matches(parsed.encodedPath)
    }

    private fun isOwnHost(url: String): Boolean {
        val origin = currentOrigin()
        if (origin.isNotEmpty() && SiteHttp.sameOrigin(origin, url)) return true
        val host = SiteHttp.hostOf(url)?.lowercase() ?: return false
        return host == "cookmana.com" || host == "www.cookmana.com"
    }

    internal fun resolveUrl(url: String, origin: String): String = SiteHttp.rewriteOrigin(url, origin)

    override suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList> =
        ParseOutcome.Failure(
            ErrorClassifier.unsupportedSite(url = listUrl, causeCode = "WORKS_UNSUPPORTED")
        )

    override suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList> {
        val origin = ctx.origin.trimEnd('/')
        val resolved = resolveUrl(workUrl, origin)
        val segments = pathSegments(resolved)
        val workId = when {
            segments.size >= 2 && (segments[0] == "episode" || segments[0] == "detail") &&
                (segments[0] == "episode" || segments.size >= 3) -> segments[1]
            segments.size == 2 && segments[0] == "detail" -> {
                // `/detail/{회차ID}`만 있으면 API로 작품 번호(parentId)를 먼저 읽는다.
                val detailUrl = "$origin/api/detail/${segments[1]}"
                when (val outcome = ctx.fetcher.get(detailUrl, accept = SiteHttp.ACCEPT_JSON)) {
                    is FetchOutcome.Failure -> return ParseOutcome.Failure(outcome.error)
                    is FetchOutcome.Success -> {
                        val root = runCatching { SiteJson.parse(outcome.result.body) }.getOrNull() as? Map<*, *>
                        val data = root?.get("data") as? Map<*, *>
                        fieldText(data, "parentId") ?: return ParseOutcome.Failure(
                            ErrorClassifier.parseOrEmpty(url = detailUrl, causeCode = "WORK_ID_MISSING")
                        )
                    }
                }
            }
            else -> return ParseOutcome.Failure(
                ErrorClassifier.unsupportedSite(url = resolved, causeCode = "WORK_ID_MISSING")
            )
        }
        val apiUrl = "$origin/api/detail-paging/$workId"
        val outcome = ctx.fetcher.get(apiUrl, accept = SiteHttp.ACCEPT_JSON)
        val body = when (outcome) {
            is FetchOutcome.Failure -> return ParseOutcome.Failure(outcome.error)
            is FetchOutcome.Success -> outcome.result.body
        }
        val root = runCatching { SiteJson.parse(body) }.getOrNull() as? Map<*, *>
            ?: return ParseOutcome.Failure(ErrorClassifier.parseOrEmpty(url = apiUrl, causeCode = "EMPTY_EPISODE_LIST"))
        val data = root["data"] as? List<*> ?: return ParseOutcome.Failure(
            ErrorClassifier.parseOrEmpty(url = apiUrl, causeCode = "EMPTY_EPISODE_LIST")
        )
        val episodes = ArrayList<SiteEpisodeItem>(data.size)
        for (item in data) {
            val map = item as? Map<*, *> ?: continue
            val episodeId = fieldText(map, "id") ?: continue
            val title = (map["title"] as? String)?.trim().orEmpty().ifEmpty { "${episodeId}화" }
            episodes.add(
                SiteEpisodeItem(
                    id = episodeId,
                    title = title,
                    url = "$origin/detail/$episodeId",
                    number = TITLE_NUMBER.find(title)?.groupValues?.getOrNull(1)?.toIntOrNull()
                )
            )
        }
        if (episodes.isEmpty()) {
            return ParseOutcome.Failure(ErrorClassifier.parseOrEmpty(url = apiUrl, causeCode = "EMPTY_EPISODE_LIST"))
        }
        return ParseOutcome.Success(EpisodeList(id, workId, null, episodes), ExtractionStage.API_JSON)
    }

    override suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode> {
        val origin = ctx.origin.trimEnd('/')
        val resolved = resolveUrl(episodeUrl, origin)
        val segments = pathSegments(resolved)
        val episodeId = episodeIdOf(segments)
            ?: return ParseOutcome.Failure(
                ErrorClassifier.unsupportedSite(url = resolved, causeCode = "INVALID_EPISODE_URL")
            )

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

        // 1단계: API/JSON — GET {COOK}/api/detail/{회차ID}
        val apiUrl = "$origin/api/detail/$episodeId"
        when (val outcome = ctx.fetcher.get(apiUrl, accept = SiteHttp.ACCEPT_JSON)) {
            is FetchOutcome.Success -> {
                val root = runCatching { SiteJson.parse(outcome.result.body) }.getOrNull() as? Map<*, *>
                val data = root?.get("data") as? Map<*, *>
                val urls = (data?.get("urls") as? String).orEmpty().trim()
                if (data != null && urls.isNotEmpty()) {
                    val cfg = ensureConfig()
                    if (cfg == null) {
                        // API가 urls를 줬는데 config.js를 못 읽으면 정적 HTML 폴백으로 넘어가지 않는다.
                        // (클라이언트 로딩 상세 페이지에는 광고·UI 아이콘만 있어 "성공"으로 오분류된다.)
                        return ParseOutcome.Failure(
                            configError ?: ErrorClassifier.parseOrEmpty(url = apiUrl, causeCode = "CONFIG_MISSING")
                        )
                    }
                    val folder3 = fieldText(data, "folder3") ?: ""
                    val folder2 = fieldText(data, "folder2") ?: ""
                    val folder = fieldText(data, "folder") ?: ""
                    val parentId = fieldText(data, "parentId") ?: ""
                    val id = fieldText(data, "id") ?: episodeId
                    val built = try {
                        CookManaUrlBuilder.build(urls, folder3, folder2, folder, parentId, id, cfg)
                    } catch (failure: SiteParserFailure) {
                        configError = failure.error
                        emptyList()
                    }
                    if (built.isNotEmpty()) {
                        val prev = fieldText(data, "prev")?.let { "$origin/detail/$it" }
                        val next = fieldText(data, "next")?.let { "$origin/detail/$it" }
                        return ParseOutcome.Success(
                            ExtractedEpisode(
                                pageUrl = resolved,
                                title = fieldText(data, "title"),
                                workId = parentId.takeIf { it.isNotBlank() },
                                episodeId = id,
                                images = built,
                                expectedCount = built.size,
                                expectedCountSource = CountSource.API_COUNT,
                                prevUrl = prev,
                                nextUrl = next,
                                cdnHosts = built.mapNotNull { it.cdnHost }.distinct(),
                                seriesTitle = fieldText(data, "parentTitle"),
                                seriesKey = parentId.takeIf { it.isNotBlank() }?.let { "$origin/episode/$it" }
                            ),
                            ExtractionStage.API_JSON
                        )
                    }
                    return ParseOutcome.Failure(
                        configError ?: ErrorClassifier.parseOrEmpty(url = apiUrl, causeCode = "NO_IMAGES")
                    )
                }
            }
            is FetchOutcome.Failure -> {
                lastError = outcome.error
                if (outcome.error.retryable) retryableError = outcome.error
                if (outcome.error.isBlocked || outcome.error.suggestsBrowser) blockedError = outcome.error
            }
        }

        // 2단계: 정적 HTML(임베드 스크립트 → 범용 <img>)
        val pageUrl = resolved
        when (val pageOutcome = ctx.fetcher.get(pageUrl, accept = SiteHttp.ACCEPT_HTML)) {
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
                    if (cfg != null) {
                        val folder3 = if (vars.has("folder3")) vars["folder3"] else ""
                        val folder2 = if (vars.has("folder2")) vars["folder2"] else ""
                        val folder = if (vars.has("folder")) vars["folder"] else ""
                        val parentId = vars["parentId"]
                        val id = vars["id"].ifBlank { episodeId }
                        val built = try {
                            CookManaUrlBuilder.build(urls, folder3, folder2, folder, parentId, id, cfg)
                        } catch (failure: SiteParserFailure) {
                            configError = failure.error
                            emptyList()
                        }
                        if (built.isNotEmpty()) {
                            val title = vars["toonTitle"].ifBlank { FamilyHtml.pageTitle(html).orEmpty() }
                            val series = vars["parentTitle"].ifBlank {
                                FamilyHtml.metaContent(html, "og:novel:book_name", "og:novel:series_name").orEmpty()
                            }
                            val (routePrev, routeNext) = routeSwitchUrls(html, origin, parentId)
                            val (linkPrev, linkNext) = FamilyHtml.prevNext(html, resolved)
                            return ParseOutcome.Success(
                                ExtractedEpisode(
                                    pageUrl = resolved,
                                    title = title.takeIf { it.isNotBlank() },
                                    workId = parentId.takeIf { it.isNotBlank() },
                                    episodeId = id.takeIf { it.isNotBlank() },
                                    images = built,
                                    expectedCount = built.size,
                                    expectedCountSource = CountSource.PAGE_DISPLAYED,
                                    prevUrl = routePrev ?: linkPrev,
                                    nextUrl = routeNext ?: linkNext,
                                    cdnHosts = built.mapNotNull { it.cdnHost }.distinct(),
                                    seriesTitle = series.takeIf { it.isNotBlank() },
                                    seriesKey = parentId.takeIf { it.isNotBlank() }?.let { "$origin/episode/$it" }
                                ),
                                ExtractionStage.STATIC_HTML
                            )
                        }
                        if (configError != null) return ParseOutcome.Failure(configError!!)
                    }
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
                            workId = vars["parentId"].takeIf { it.isNotBlank() },
                            episodeId = (vars["id"].ifBlank { episodeId }).takeIf { it.isNotBlank() },
                            images = images,
                            expectedCount = images.size,
                            expectedCountSource = CountSource.PAGE_DISPLAYED,
                            prevUrl = prev,
                            nextUrl = next,
                            cdnHosts = images.mapNotNull { it.cdnHost }.distinct(),
                            seriesTitle = vars["parentTitle"].ifBlank {
                                FamilyHtml.metaContent(html, "og:novel:book_name", "og:novel:series_name").orEmpty()
                            }.takeIf { it.isNotBlank() }
                        ),
                        ExtractionStage.STATIC_HTML
                    )
                }
                val htmlError = ErrorClassifier.classifyHtml(
                    html = html,
                    url = resolved,
                    fallbackCauseCode = "NO_IMAGES"
                )
                if (htmlError.isBlocked || htmlError.suggestsBrowser) blockedError = htmlError
                lastError = htmlError
            }
        }

        // 3단계: 동적 WebView 스크롤 DOM(수집기가 있을 때만)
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
                                workId = null,
                                episodeId = episodeId,
                                images = images,
                                expectedCount = collected.displayedCount.takeIf { it > 0 } ?: images.size,
                                expectedCountSource = CountSource.PAGE_DISPLAYED,
                                cdnHosts = images.mapNotNull { it.cdnHost }.distinct()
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

    private fun episodeIdOf(segments: List<String>): String? {
        if (segments.size >= 2 && (segments[0] == "detail" || segments[0] == "episode")) {
            val candidate = segments[1]
            if (candidate.isNotEmpty() && candidate.all { it.isDigit() }) return candidate
        }
        return null
    }

    private fun pathSegments(url: String): List<String> =
        url.toHttpUrlOrNull()?.pathSegments?.filter { it.isNotEmpty() }.orEmpty()

    private fun fieldText(map: Map<*, *>?, key: String): String? {
        val value = map?.get(key) ?: return null
        val text = when (value) {
            is String -> value.trim()
            is Number -> value.toString()
            else -> null
        }
        return text?.takeIf { it.isNotEmpty() }
    }

    private fun routeSwitchUrls(html: String, origin: String, parentId: String): Pair<String?, String?> {
        if (parentId.isBlank()) return null to null
        val prev = DETAIL_PREV.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: DETAIL_PREV_REVERSED.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        val next = DETAIL_NEXT.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
            ?: DETAIL_NEXT_REVERSED.find(html)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
        return prev?.let { "$origin/detail/$parentId/$it" } to next?.let { "$origin/detail/$parentId/$it" }
    }

    companion object {
        private val EPISODE_PATH = Regex("""^/(detail|episode)/[0-9]{1,20}/?$""")
        private val TITLE_NUMBER = Regex("""(\d+)\s*화\s*$""")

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

/** 쿡마나·kmana 회차 주소 판별에 쓰는 공용 도우미. */
internal fun isComicPageHost(url: String, origin: String, vararg defaultHosts: String): Boolean {
    val parsed = url.trim().toHttpUrlOrNull() ?: return false
    if (parsed.scheme != "http" && parsed.scheme != "https") return false
    if (origin.isNotBlank() && SiteHttp.sameOrigin(origin, url)) return true
    val host = parsed.host.lowercase()
    return defaultHosts.any { host == it }
}

/** [ComicExtractor] 호환을 위해 남긴 상수 참조(범용 규칙의 광고 거르기와 같은 목록을 쓴다). */
internal val PARSER_SKIP_PATTERNS: Regex get() = ComicExtractor.SKIP_PATTERNS
