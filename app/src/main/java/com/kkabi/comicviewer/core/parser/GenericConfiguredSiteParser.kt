package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.error.ErrorClassifier
import kotlinx.coroutines.delay
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** 여러 사용자 설정 서버의 동일한 상세 API를 한 구현으로 처리한다. */
class GenericConfiguredSiteParser(
    private val sourceProvider: ConfiguredSiteSourceProvider,
    private val clock: () -> Long = System::currentTimeMillis,
    private val sourcePacingMillis: Long = DEFAULT_SOURCE_PACING_MS
) : SiteParser {

    override val id: String = ID
    override val displayName: String = DISPLAY_NAME
    override val siteTargetKey: String = TARGET_KEY
    override val preferredOrigin: String?
        get() = orderedSources().firstOrNull()?.baseUrl

    override fun canHandle(url: String): Boolean =
        episodeIdFromUrl(url) != null && orderedSources().any { SiteHttp.sameOrigin(url, it.baseUrl) }

    override suspend fun listWorks(listUrl: String, ctx: ParserContext): ParseOutcome<WorkList> =
        ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = listUrl, causeCode = "WORKS_UNSUPPORTED"))

    override suspend fun listEpisodes(workUrl: String, ctx: ParserContext): ParseOutcome<EpisodeList> =
        ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = workUrl, causeCode = "EPISODES_UNSUPPORTED"))

    override suspend fun extractImageUrls(episodeUrl: String, ctx: ParserContext): ParseOutcome<ExtractedEpisode> {
        val episodeId = episodeIdFromUrl(episodeUrl)
            ?: return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = episodeUrl, causeCode = "INVALID_EPISODE_ID"))
        val sources = orderedSources().take(MAX_SOURCE_ATTEMPTS)
        if (sources.isEmpty()) {
            return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = episodeUrl, causeCode = "NO_CONFIGURED_SOURCE"))
        }

        var lastError = ErrorClassifier.unsupportedSite(url = episodeUrl, causeCode = "NO_CONFIGURED_SOURCE")
        for ((index, source) in sources.withIndex()) {
            val base = source.baseUrl.trimEnd('/')
            val apiUrl = "$base/api/detail/$episodeId"
            paceRequest()
            val apiOutcome = ctx.fetcher.get(
                url = apiUrl,
                headers = mapOf("Referer" to "$base/", "Cookie" to ""),
                accept = SiteHttp.ACCEPT_JSON
            )
            val body = when (apiOutcome) {
                is FetchOutcome.Success -> apiOutcome.result.body
                is FetchOutcome.Failure -> {
                    lastError = apiOutcome.error
                    continue
                }
            }

            try {
                val data = detailData(body, apiUrl)
                val rawNames = data["urls"] as? String
                    ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "DETAIL_URLS_MISSING"))
                val folder3 = data["folder3"] as? String
                    ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "DETAIL_FOLDER_MISSING"))
                val names = splitFileNames(rawNames)
                if (names.isEmpty()) throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "NO_IMAGES"))
                if (names.size > MAX_IMAGES) {
                    throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "IMAGE_LIMIT_EXCEEDED"))
                }

                val sourceContext = ctx.copy(origin = base)
                val config = loadConfigOrThrow(sourceContext)
                val cdnBase = config.dnsSrc2
                    ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(config.origin, causeCode = "CDN_CONFIG_MISSING"))
                val images = buildImages(names, folder3, cdnBase, SiteHttp.rewriteOrigin(episodeUrl, base))
                if (images.isEmpty()) throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "NO_IMAGES"))

                val workId = text(data["workId"]) ?: text(data["parentId"])
                val workTitle = text(data["workTitle"]) ?: text(data["parentTitle"])
                val pageUrl = SiteHttp.rewriteOrigin(episodeUrl, base)
                return ParseOutcome.Success(
                    ExtractedEpisode(
                        pageUrl = pageUrl,
                        title = text(data["title"]),
                        workId = workId,
                        episodeId = text(data["id"]) ?: episodeId,
                        images = images,
                        expectedCount = images.size,
                        expectedCountSource = CountSource.API_COUNT,
                        seriesTitle = workTitle,
                        seriesKey = workId,
                        cdnHosts = images.mapNotNull { it.cdnHost }.distinct(),
                        sourceUrl = base,
                        collectedAtMillis = clock()
                    ),
                    ExtractionStage.API_JSON
                )
            } catch (failure: SiteParserFailure) {
                lastError = failure.error
            }
        }
        return ParseOutcome.Failure(lastError)
    }

    private fun orderedSources(): List<ConfiguredSiteSource> = sourceProvider.sources()
        .filter { it.enabled && it.baseUrl.isNotBlank() }
        .sortedBy { it.priority }

    private suspend fun paceRequest() {
        if (sourcePacingMillis > 0L) delay(sourcePacingMillis)
    }

    private suspend fun loadConfigOrThrow(ctx: ParserContext): ConfigJs {
        val origin = ctx.origin.trimEnd('/')
        val revision = com.kkabi.comicviewer.localapi.ApiSettings.originRevision()
        ctx.configCache.get(origin, revision)?.let { return it }
        val configUrl = "$origin/js/config.js"
        paceRequest()
        val response = ctx.fetcher.get(
            url = configUrl,
            headers = mapOf("Referer" to "$origin/", "Cookie" to ""),
            accept = "*/*"
        )
        val text = when (response) {
            is FetchOutcome.Success -> response.result.body
            is FetchOutcome.Failure -> throw SiteParserFailure(response.error)
        }
        val config = ConfigJsParser.parse(text, origin)
            ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(configUrl, causeCode = "CONFIG_MISSING"))
        ctx.configCache.put(origin, revision, config)
        return config
    }

    private fun detailData(body: String, apiUrl: String): Map<*, *> {
        val root = SiteJson.parse(body) as? Map<*, *>
            ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "DETAIL_JSON_INVALID"))
        return root["data"] as? Map<*, *>
            ?: throw SiteParserFailure(ErrorClassifier.parseOrEmpty(apiUrl, causeCode = "DETAIL_DATA_MISSING"))
    }

    private fun splitFileNames(raw: String): List<String> {
        val unique = LinkedHashSet<String>()
        for (entry in raw.split(',')) {
            val name = entry.trim().substringBefore('?').substringBefore('#').substringAfterLast('/')
            if (name.isNotBlank() && name != "." && name != "..") unique.add(name)
        }
        return unique.toList()
    }

    private fun buildImages(names: List<String>, folder3: String, cdnBase: String, referer: String): List<DigImage> {
        val folderParts = folder3.split('/').filter { it.isNotBlank() }
        if (folderParts.isEmpty() || folderParts.any { it == "." || it == ".." || '\\' in it }) return emptyList()
        val base = cdnBase.toHttpUrlOrNull() ?: return emptyList()
        val distinct = LinkedHashSet<String>()
        val output = ArrayList<DigImage>(names.size)
        for (name in names) {
            if (name == "." || name == ".." || '\\' in name) continue
            val builder = base.newBuilder().addPathSegment("kr")
            folderParts.forEach { builder.addPathSegment(it) }
            builder.addPathSegment(name)
            val imageUrl = builder.build().toString()
            if (distinct.add(imageUrl)) {
                output.add(DigImage(output.size, imageUrl, SiteHttp.hostOf(imageUrl), referer))
            }
        }
        return output
    }

    private fun episodeIdFromUrl(raw: String): String? {
        val url = raw.trim().toHttpUrlOrNull() ?: return null
        val tail = url.pathSegments.lastOrNull()?.takeIf { it.isNotBlank() } ?: return null
        val candidate = when {
            tail.endsWith(".html", true) -> tail.dropLast(5)
            tail.endsWith(".htm", true) -> tail.dropLast(4)
            else -> tail
        }
        return candidate.takeIf { ID_PATTERN.matches(it) }
    }

    private fun text(value: Any?): String? = (value as? String)?.trim()?.takeIf { it.isNotEmpty() }

    companion object {
        const val ID = "configured-site-parser"
        const val DISPLAY_NAME = "설정된 사이트"
        const val TARGET_KEY = "configured_site_sources"
        const val MAX_SOURCE_ATTEMPTS = 10
        const val MAX_IMAGES = 500
        const val DEFAULT_SOURCE_PACING_MS = 250L
        const val DEFAULT_IMAGE_PACING_MS = 250L
        private val ID_PATTERN = Regex("[A-Za-z0-9_-]{1,128}")
    }
}
