package com.kkabi.comicviewer.core.source

import org.jsoup.nodes.Element

/**
 * 마지막 fallback 소스. 모든 사이트를 받고, 여러 단계로 이미지를 찾는다.
 *
 * 이미지 주소 탐색 규칙은 [ImageUrlDiscoverer]로 옮겼다(단일 속성 의존 금지). 이 클래스는
 * 그 규칙을 소스 옵션과 함께 감싸기만 한다.
 *
 * 파이프라인(위에서부터, [ImageDiscoveryOptions.DEFAULT_ATTRIBUTE_PRIORITY]):
 * 1. `data-pagespeed-lazy-src` → `data-src` → `data-srcset`/`srcset` → `data-aload` →
 *    `data-original` → `data-lazy-src` → `src` (자리표시자 값이면 다음 속성으로 넘어간다)
 * 2. 페이지가 정한 랜덤 `data-*` 속성 키(`data_attribute = "xxxx"` → `data-xxxx`)와
 *    이름을 모르는 `data-*` 중 값이 이미지 주소처럼 생긴 것
 * 3. `srcset` 후보를 [ImageDiscoveryOptions.srcsetStrategy]로 하나 고른다(기본: 첫 후보)
 * 그 뒤 자리표시자·아이콘·로고·광고를 거르고, 숨김(`display:none`·`hidden`, 소스 옵션)을 빼고,
 * 상대 주소를 절대 주소로 바꾼 뒤 중복을 제거한다.
 *
 * 이 소스는 회차 페이지의 제목을 정하지 않는다([ComicPageExtraction.title]은 null).
 * 제목은 [com.kkabi.comicviewer.core.ComicExtractor]가 페이지에서 그대로 읽는다.
 */
open class GenericComicSiteSource : ComicSiteSource {

    override val id: String = ID

    override val displayName: String get() = "범용"

    /** 이 소스의 이미지 탐색 설정. 사이트별 소스가 바꿀 수 있다. */
    protected open val discoveryOptions: ImageDiscoveryOptions
        get() = ImageDiscoveryOptions(maxImages = MAX_IMAGES)

    /** `srcset` 선택 전략(소스 옵션에서 그대로 노출). */
    override val srcsetStrategy: SrcsetStrategy get() = discoveryOptions.srcsetStrategy

    /** 숨김 이미지를 뺄지(소스 옵션에서 그대로 노출). */
    override val excludeHiddenImages: Boolean get() = discoveryOptions.excludeHidden

    private fun discoverer(): ImageUrlDiscoverer = ImageUrlDiscoverer(discoveryOptions)

    override fun canHandle(url: String): Boolean = true

    override fun resolve(url: String): String = ComicUrls.normalize(url) ?: url.trim()

    override fun extractPages(html: String, baseUrl: String): ComicPageExtraction =
        discoverer().discover(html, baseUrl, id)

    override fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest = SiteRequest(
        url = imageUrl,
        headers = buildMap {
            if (pageUrl.isNotBlank()) put("Referer", pageUrl)
            put("User-Agent", DEFAULT_USER_AGENT)
            put("Accept", IMAGE_ACCEPT)
            put("Accept-Language", DEFAULT_LANGUAGE)
        }
    )

    override fun dedupeKey(url: String): String = ComicUrls.dedupeKey(url)

    override fun browserRequirement(): BrowserRequirement = BrowserRequirement.CLOUDFLARE_LIKE

    /** 이 요소가 숨겨져 있거나 실질적으로 보이지 않는지(`display:none`, `hidden`, 1~2px). */
    protected open fun isHiddenImage(element: Element): Boolean = discoverer().isHidden(element)

    /** 이 요소에서 이미지 주소 하나를 고른다. */
    protected open fun pickUrl(element: Element): String? = discoverer().pickUrl(element)

    /** 랜덤 `data-*` 속성 키([dynamicAttributeKey])를 알고 있을 때의 탐색. */
    protected open fun pickUrl(element: Element, dynamicAttributeKey: String?): String? =
        discoverer().pickUrl(element, dynamicAttributeKey)

    companion object {
        const val ID = "generic"

        /** 한 화에서 찾을 이미지 장수 상한(실수로 목록 전체를 긁지 않게). */
        const val MAX_IMAGES = 120

        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"

        const val DEFAULT_LANGUAGE = "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7"

        const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

        /** 후보 요소 선택자(기존 이름 유지). */
        const val CANDIDATE_SELECTOR: String = ImageDiscoveryOptions.DEFAULT_CANDIDATE_SELECTOR
    }
}
