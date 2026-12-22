package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.error.ErrorClassifier
import kotlinx.coroutines.runBlocking

/**
 * P1 3사 파서 레지스트리 — 주소에 맞는 [SiteParser]를 고르고, 호출 시점의 `ApiSettings` origin으로
 * [ParserContext]를 만든다.
 *
 * 기본 생성([default])은 `ApiSettingsOrigins`(설정 주소 4개 중 3개) + [OkHttpPageFetcher] + [SiteConfigCache]를
 * 쓴다. 단위 테스트는 [origins]에 [MutableSiteOrigins], [fetcher]에 테스트용 [OkHttpPageFetcher]를 넣는다.
 */
class SiteParserRegistry(
    val parsers: List<SiteParser> = defaultParsers(),
    val origins: SiteOriginSource = ApiSettingsOrigins,
    val fetcher: PageFetcher = OkHttpPageFetcher(),
    val dom: DynamicDomCollector? = null,
    val configCache: SiteConfigCache = SiteConfigCache(),
    val configuredSources: ConfiguredSiteSourceProvider = EmptyConfiguredSiteSources
) {

    fun parserFor(url: String): SiteParser? =
        parsers.firstOrNull { runCatching { it.canHandle(url) }.getOrDefault(false) }

    fun parserById(id: String): SiteParser? =
        parsers.firstOrNull { it.id == id }

    /** [parser]의 지금 설정 origin(호출 시점 읽기). */
    fun originOf(parser: SiteParser): String =
        (parser.preferredOrigin ?: origins.originFor(parser.id)).trimEnd('/')

    /** [parser] 호출용 문맥. origin은 호출할 때마다 새로 읽는다(캐시 금지). */
    fun contextFor(parser: SiteParser): ParserContext = ParserContext(
        fetcher = fetcher,
        dom = dom,
        origin = originOf(parser),
        configCache = configCache
    )

    suspend fun listWorks(url: String): ParseOutcome<WorkList> {
        val parser = parserFor(url)
            ?: return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = url, causeCode = "UNSUPPORTED_SITE"))
        return parser.listWorks(url, contextFor(parser))
    }

    suspend fun listEpisodes(url: String): ParseOutcome<EpisodeList> {
        val parser = parserFor(url)
            ?: return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = url, causeCode = "UNSUPPORTED_SITE"))
        return parser.listEpisodes(url, contextFor(parser))
    }

    suspend fun extractImageUrls(url: String): ParseOutcome<ExtractedEpisode> {
        val parser = parserFor(url)
            ?: return ParseOutcome.Failure(ErrorClassifier.unsupportedSite(url = url, causeCode = "UNSUPPORTED_SITE"))
        return parser.extractImageUrls(url, contextFor(parser))
    }

    /** 회차 주소 [url]을 지금 설정 origin으로 다시 해석한다(파서가 없으면 원본 정리만). */
    fun resolvePageUrl(url: String): String {
        val parser = parserFor(url) ?: return url.trim()
        val origin = originOf(parser)
        return SiteHttp.rewriteOrigin(url, origin)
    }

    companion object {
        /** 기존 parser 우선, 그 외 회차는 공통 configured parser 하나로 처리한다. */
        fun defaultParsers(
            origins: SiteOriginSource = ApiSettingsOrigins,
            configuredSources: ConfiguredSiteSourceProvider = EmptyConfiguredSiteSources
        ): List<SiteParser> = listOf(
            CookManaSiteParser(origins),
            KmanaSiteParser(origins),
            MarumaruSpaParser(origins),
            GenericConfiguredSiteParser(configuredSources)
        )

        /** 앱 전체가 공유하는 기본 레지스트리. */
        private val DEFAULT: SiteParserRegistry by lazy { SiteParserRegistry() }

        fun default(): SiteParserRegistry = DEFAULT

        /** 테스트·진단용으로 문맥을 바꿔 만드는 편의 팩토리. */
        fun create(
            origins: SiteOriginSource = ApiSettingsOrigins,
            fetcher: PageFetcher = OkHttpPageFetcher(),
            dom: DynamicDomCollector? = null,
            configCache: SiteConfigCache = SiteConfigCache(),
            configuredSources: ConfiguredSiteSourceProvider = EmptyConfiguredSiteSources
        ): SiteParserRegistry = SiteParserRegistry(
            parsers = defaultParsers(origins, configuredSources),
            origins = origins,
            fetcher = fetcher,
            dom = dom,
            configCache = configCache,
            configuredSources = configuredSources
        )
    }
}

/** [ComicExtractor] 같은 블로킹 호출부가 파서를 부를 때 쓰는 브리지. */
internal fun SiteParserRegistry.extractImageUrlsBlocking(url: String): ParseOutcome<ExtractedEpisode> =
    runBlocking { extractImageUrls(url) }
