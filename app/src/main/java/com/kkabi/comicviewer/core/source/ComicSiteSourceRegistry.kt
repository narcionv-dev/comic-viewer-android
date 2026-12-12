package com.kkabi.comicviewer.core.source

/**
 * 주소 하나에 맞는 [ComicSiteSource]를 골라 주는 레지스트리.
 *
 * 규칙은 단순하다.
 * 1. 전용 소스([ManatokiComicSiteSource] 등) 중 [ComicSiteSource.canHandle]이 참인 것을 먼저 쓴다.
 * 2. 맞는 전용 소스가 없거나, 전용 소스가 이미지를 하나도 못 찾으면 [GenericComicSiteSource]로 넘어간다.
 *
 * 전용 소스가 실패해도 앱이 멈추지 않는 이유가 2번이다. 사이트가 개편돼 규칙이 깨져도
 * 범용 파이프라인이 마지막으로 받아 준다.
 *
 * 레지스트리는 상태가 없어서(사이트별 소스 객체만 들고 있다) 앱 전체가 하나를 공유해도 된다.
 * 기본 세트는 [default]가 돌려준다.
 */
class ComicSiteSourceRegistry(sources: List<ComicSiteSource> = defaultSources()) {

    /** 등록 순서대로의 소스들. fallback(범용)은 여기 넣지 않아도 된다. */
    private val allSources: List<ComicSiteSource> = sources

    /** 전용 소스(범용 제외). 등록 순서가 우선순위다. */
    private val dedicated: List<ComicSiteSource> = sources.filter { it.id != GenericComicSiteSource.ID }

    /** 마지막 fallback. 없으면 새로 만든다. */
    val fallback: ComicSiteSource =
        sources.firstOrNull { it.id == GenericComicSiteSource.ID } ?: GenericComicSiteSource()

    /** [url]에 쓸 소스 후보(전용 → 범용). */
    fun candidatesFor(url: String): List<ComicSiteSource> {
        val matched = dedicated.filter { runCatching { it.canHandle(url) }.getOrDefault(false) }
        return matched + fallback
    }

    /** [url]에 실제로 쓸 소스 하나(전용이 없으면 범용). */
    fun forUrl(url: String): ComicSiteSource =
        candidatesFor(url).firstOrNull { it.id != GenericComicSiteSource.ID } ?: fallback

    /** 주소를 그 주소의 소스 규칙으로 표준화한다. */
    fun resolve(url: String): String = runCatching { forUrl(url).resolve(url) }.getOrDefault(url.trim())

    /**
     * [pageUrl] 페이지의 HTML에서 이미지 목록을 뽑는다.
     *
     * [source]를 넘기면 그 소스만 쓴다(테스트·디버깅용). 넘기지 않으면 전용 소스부터 차례로 시도하고,
     * 이미지를 하나라도 찾은 첫 소스에서 멈춘다. 모두 실패하면 범용 소스의 결과(빈 목록)를 돌려준다.
     */
    fun extractPages(
        html: String,
        pageUrl: String,
        source: ComicSiteSource? = null
    ): ComicPageExtraction {
        val chain = if (source != null) listOf(source) else candidatesFor(pageUrl)
        for (candidate in chain) {
            val result = runCatching { candidate.extractPages(html, pageUrl) }.getOrNull() ?: continue
            if (result.images.isNotEmpty()) return result
        }
        return ComicPageExtraction(fallback.id, null, emptyList())
    }

    /** 이미지 한 장을 받을 헤더. [pageUrl]에 맞는 소스의 규칙을 쓴다. */
    fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest =
        runCatching { forUrl(pageUrl).buildRequest(pageUrl, imageUrl) }
            .getOrDefault(SiteRequest(imageUrl))

    /** 같은 그림인지 판정하는 키(범용 규칙). */
    fun dedupeKey(url: String): String = fallback.dedupeKey(url)

    /** [url]의 소스가 브라우저 흐름을 필요로 할 수 있는지. */
    fun browserRequirement(url: String): BrowserRequirement =
        runCatching { forUrl(url).browserRequirement() }.getOrDefault(BrowserRequirement.NONE)

    /** 등록된 모든 소스(범용 포함). */
    fun all(): List<ComicSiteSource> = allSources + if (allSources.any { it.id == fallback.id }) emptyList() else listOf(fallback)

    companion object {

        /** 앱 전체가 함께 쓰는 기본 레지스트리(상태가 없어 공유해도 안전하다). */
        private val DEFAULT: ComicSiteSourceRegistry by lazy { ComicSiteSourceRegistry() }

        /** 기본 소스 세트: 전용 소스들 + 범용. */
        fun defaultSources(): List<ComicSiteSource> = listOf(
            ManatokiComicSiteSource(),
            GenericComicSiteSource()
        )

        /** 기본 레지스트리. 앱·테스트가 같은 객체를 쓴다. */
        fun default(): ComicSiteSourceRegistry = DEFAULT
    }
}
