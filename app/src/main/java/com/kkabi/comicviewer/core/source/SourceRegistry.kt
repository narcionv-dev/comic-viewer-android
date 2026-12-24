package com.kkabi.comicviewer.core.source

import com.kkabi.comicviewer.core.download.DownloadErrors
import com.kkabi.comicviewer.core.parser.SiteParserRegistry

/**
 * 주소 하나에 맞는 다운로드 소스를 고른다(거대한 if/else 금지).
 *
 * 우선순위:
 * 1. **전용 소스** — [ManatokiComicSiteSource]처럼 그 사이트 규칙을 아는 [ComicSiteSource]
 * 2. **기존 프로젝트 파서** — [SiteParserRegistry]의 3사 통합 파서([LegacySiteParserSource] 어댑터)
 * 3. **Generic Source** — [GenericComicSiteSource] (지연 로딩·랜덤 data-*·srcset 탐색)
 * 4. **지원하지 않는 사이트** — [Resolution.Unsupported]로 명확한 [com.kkabi.comicviewer.core.download.DownloadError] 반환
 *
 * 기존 [ComicSiteSourceRegistry]는 정적 HTML 추출 경로([com.kkabi.comicviewer.core.ComicExtractor])가
 * 그대로 쓰고, 이 레지스트리는 다운로드 엔진([com.kkabi.comicviewer.core.download.DownloadScheduler])이 쓴다.
 */
class SourceRegistry(
    private val comicSources: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default(),
    private val siteParsers: SiteParserRegistry? = null,
    private val allowGeneric: Boolean = true
) {

    /** 고른 소스의 종류. */
    enum class Kind { DEDICATED, LEGACY_PARSER, GENERIC }

    /** 소스 선택 결과. */
    sealed interface Resolution {
        data class Resolved(val source: ComicSiteSource, val kind: Kind) : Resolution
        data class Unsupported(val url: String, val error: com.kkabi.comicviewer.core.download.DownloadError) : Resolution
    }

    /** 기존 파서를 [ComicSiteSource]로 감싼 어댑터들(레지스트리가 살아 있으면 지연 생성). */
    private val legacySources: List<ComicSiteSource> by lazy {
        siteParsers?.parsers.orEmpty().map { parser -> LegacySiteParserSource(parser, siteParsers!!) }
    }

    /** [url]을 받아 줄 소스를 고른다. 지원하지 않으면 [Resolution.Unsupported]. */
    fun resolve(url: String): Resolution {
        val normalized = ComicUrls.normalize(url)
            ?: return Resolution.Unsupported(
                url = url,
                error = DownloadErrors.fromReason(
                    com.kkabi.comicviewer.core.download.DownloadFailureReason.INVALID_URL,
                    detail = "주소를 해석할 수 없어요: ${url.take(120)}"
                )
            )

        // 1) 전용 소스(Generic 제외) — 등록 순서가 우선순위다.
        val dedicated = runCatching {
            comicSources.candidatesFor(normalized)
                .firstOrNull { it.id != GenericComicSiteSource.ID && it.canHandle(normalized) }
        }.getOrNull()
        if (dedicated != null) return Resolution.Resolved(dedicated, Kind.DEDICATED)

        // 2) 기존 프로젝트 파서(3사 통합 파서·configured source).
        val legacy = runCatching {
            legacySources.firstOrNull { it.canHandle(normalized) }
        }.getOrNull()
        if (legacy != null) return Resolution.Resolved(legacy, Kind.LEGACY_PARSER)

        // 3) 범용 소스.
        if (allowGeneric) return Resolution.Resolved(comicSources.fallback, Kind.GENERIC)

        // 4) 지원하지 않는다.
        return Resolution.Unsupported(
            url = normalized,
            error = DownloadErrors.parse("지원하지 않는 사이트예요: ${ComicUrls.host(normalized).orEmpty()}")
        )
    }

    /** [url]에 쓸 소스. 지원하지 않으면 null. */
    fun find(url: String): ComicSiteSource? = (resolve(url) as? Resolution.Resolved)?.source

    /** [url]에 쓸 소스. 지원하지 않으면 [IllegalArgumentException]. */
    fun require(url: String): ComicSiteSource =
        find(url) ?: throw IllegalArgumentException("지원하지 않는 사이트예요.")

    /** [url]을 고른 소스 규칙으로 정규화한다(고를 수 없으면 일반 정규화). */
    fun normalize(url: String): String {
        val resolved = resolve(url)
        return when (resolved) {
            is Resolution.Resolved -> resolved.source.normalizeUrl(url)
            is Resolution.Unsupported -> ComicUrls.canonicalize(url) ?: url.trim()
        }
    }

    companion object {
        /** 기존 파서 레지스트리와 함께 기본 소스 레지스트리를 만든다. */
        fun default(siteParsers: SiteParserRegistry? = SiteParserRegistry.default()): SourceRegistry =
            SourceRegistry(ComicSiteSourceRegistry.default(), siteParsers)
    }
}
