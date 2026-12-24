package com.kkabi.comicviewer.core.source

import com.kkabi.comicviewer.core.download.DownloadErrorType
import com.kkabi.comicviewer.core.download.DownloadErrors
import com.kkabi.comicviewer.core.error.ErrorSanitizer
import com.kkabi.comicviewer.core.parser.ParseOutcome
import com.kkabi.comicviewer.core.parser.SiteParser
import com.kkabi.comicviewer.core.parser.SiteParserRegistry

/**
 * 기존 3사 통합 파서([SiteParser] — 쿡마나·kmana·마루마루·공통 configured source)를
 * 다운로드 엔진의 [ComicSiteSource]로 이어 주는 어댑터.
 *
 * 새 엔진은 [ComicSiteSource.getPages]·[getEpisodes]만 보고, 실제 추출·네트워크는
 * 검증된 기존 파서가 그대로 한다(파서 재작성 금지). 오류도 기존 P0-2 분류([ParseOutcome.Failure])를
 * 표준 [com.kkabi.comicviewer.core.download.DownloadError]로 옮기기만 한다.
 */
class LegacySiteParserSource(
    private val parser: SiteParser,
    private val registry: SiteParserRegistry
) : ComicSiteSource {

    override val id: String = "parser:${parser.id}"

    override val displayName: String get() = parser.displayName

    override val maxConcurrent: Int get() = 4

    override fun canHandle(url: String): Boolean =
        runCatching { parser.canHandle(url) }.getOrDefault(false)

    override fun resolve(url: String): String = registry.resolvePageUrl(url)

    override fun normalizeUrl(url: String): String = registry.resolvePageUrl(url)

    /** 정적 HTML 추출은 이 파서가 하지 않는다(네트워크 단계인 [getPages]를 쓴다). */
    override fun extractPages(html: String, baseUrl: String): ComicPageExtraction =
        ComicPageExtraction(id, null, emptyList())

    override fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest = SiteRequest(
        url = imageUrl,
        headers = buildMap {
            put("User-Agent", DEFAULT_USER_AGENT)
            if (pageUrl.isNotBlank()) put("Referer", pageUrl)
        }
    )

    override fun dedupeKey(url: String): String = ComicUrls.dedupeKey(url)

    override fun browserRequirement(): BrowserRequirement = BrowserRequirement.CLOUDFLARE_LIKE

    override fun requiresBrowser(url: String): Boolean = true

    override fun allowedCookieDomains(url: String): Set<String> = setOfNotNull(
        ComicUrls.host(url),
        runCatching { ComicUrls.host(registry.originOf(parser)) }.getOrNull()
    )

    override suspend fun getEpisodes(url: String, session: SourceSession): List<Episode> {
        val outcome = runCatching { parser.listEpisodes(normalizeUrl(url), registry.contextFor(parser)) }
            .getOrNull() ?: return emptyList()
        return when (outcome) {
            is ParseOutcome.Failure -> emptyList()
            is ParseOutcome.Success -> outcome.value.episodes.mapIndexed { index, item ->
                Episode(
                    id = item.id.ifBlank { ComicUrls.episodeId(item.url) ?: item.url },
                    title = item.title,
                    url = item.url,
                    number = item.number ?: (index + 1)
                )
            }
        }
    }

    override suspend fun getPages(episode: Episode, session: SourceSession): SourceResult {
        val url = normalizeUrl(episode.url)
        val outcome = runCatching { parser.extractImageUrls(url, registry.contextFor(parser)) }
            .getOrElse { throwable ->
                return SourceResult.Failure(
                    DownloadErrors.fromThrowable(throwable, "기존 파서(${parser.id}) 실행 실패")
                )
            }
        return when (outcome) {
            is ParseOutcome.Failure -> {
                val error = DownloadErrors.from(outcome.error)
                val needsBrowser = outcome.error.suggestsBrowser ||
                    error.type == DownloadErrorType.NEEDS_BROWSER ||
                    error.type == DownloadErrorType.LOGIN_REQUIRED
                if (needsBrowser) {
                    SourceResult.NeedsBrowser(
                        reason = outcome.error.causeCode?.lowercase() ?: "cloudflare",
                        host = ErrorSanitizer.safeHost(url).orEmpty(),
                        url = url,
                        statusCode = outcome.error.httpStatus
                    )
                } else {
                    SourceResult.Failure(error)
                }
            }

            is ParseOutcome.Success -> {
                val value = outcome.value
                if (value.images.isEmpty()) {
                    SourceResult.Failure(
                        DownloadErrors.parse("이미지를 찾지 못했어요(0장): ${ComicUrls.dedupeKey(value.pageUrl)}")
                    )
                } else {
                    val pages = value.images
                        .sortedBy { it.index }
                        .map { image ->
                            ComicPageImage(
                                url = image.url,
                                sourceId = id,
                                referer = image.referer ?: value.pageUrl
                            )
                        }
                    val title = value.title?.takeIf { it.isNotBlank() }
                    SourceResult.Success(
                        episode = episode.copy(url = value.pageUrl, title = title ?: episode.title),
                        pages = pages,
                        title = title
                    )
                }
            }
        }
    }

    companion object {
        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"
    }
}
