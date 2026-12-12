package com.kkabi.comicviewer.core.source

import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 마지막 fallback 소스. 모든 사이트를 받고, 여러 단계로 이미지를 찾는다.
 *
 * 파이프라인(위에서부터 차례로):
 * 1. **난독 `data-*` 속성** — 속성 이름이 페이지마다 바뀌는 사이트(마나토끼류). 값이 이미지 주소처럼
 *    생겼으면(`.jpg`, `/img/` 등) 채택한다.
 * 2. **알려진 지연 로딩 속성** — `data-original`, `data-lazy-src`, `data-lazy`, `data-echo`,
 *    `data-src`, `data-url`, `data-original-src`.
 * 3. **`srcset` / `data-srcset`** — 첫 후보.
 * 4. **`src`** — 마지막.
 * 그 뒤 자리표시자(`blank.gif`·`spacer`·`/img/cang`)·아이콘·로고·광고를 거르고,
 * `display:none`/`hidden` 안에 숨은 이미지를 빼고, 상대 주소를 절대 주소로 바꾼 뒤 중복을 제거한다.
 *
 * 이 소스는 회차 페이지의 제목을 정하지 않는다([ComicPageExtraction.title]은 null).
 * 제목은 [com.kkabi.comicviewer.core.ComicExtractor]가 페이지에서 그대로 읽는다.
 */
open class GenericComicSiteSource : ComicSiteSource {

    override val id: String = ID

    override val displayName: String get() = "범용"

    override fun canHandle(url: String): Boolean = true

    override fun resolve(url: String): String = ComicUrls.normalize(url) ?: url.trim()

    override fun extractPages(html: String, baseUrl: String): ComicPageExtraction {
        if (html.isEmpty()) return ComicPageExtraction(id, null, emptyList())
        val doc = Jsoup.parse(html, baseUrl)
        val found = LinkedHashMap<String, ComicPageImage>(64)

        for (element in doc.select(CANDIDATE_SELECTOR)) {
            if (found.size >= MAX_IMAGES) break
            if (isHiddenImage(element)) continue
            val raw = pickUrl(element) ?: continue
            val absolute = ComicUrls.absolute(baseUrl, raw) ?: continue
            if (ComicUrls.isPlaceholder(absolute) || ComicUrls.shouldSkip(absolute)) continue
            val key = dedupeKey(absolute)
            if (found.containsKey(key)) continue
            found[key] = ComicPageImage(absolute, id)
        }

        return ComicPageExtraction(id, null, found.values.toList())
    }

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
    protected open fun isHiddenImage(element: Element): Boolean {
        if (element.tagName().equals("meta", true)) return true
        val width = element.attr("width").trim().toIntOrNull()
        if (width != null && width <= 2) return true
        val height = element.attr("height").trim().toIntOrNull()
        if (height != null && height <= 2) return true

        var current: Element? = element
        var depth = 0
        while (current != null && depth < MAX_ANCESTOR_DEPTH) {
            val style = current.attr("style").lowercase()
            if (style.contains("display:none") || style.contains("display: none") ||
                style.contains("visibility:hidden") || style.contains("visibility: hidden")
            ) {
                return true
            }
            if (current.hasAttr("hidden")) return true
            current = current.parent()
            depth++
        }
        return false
    }

    /** 1~4단계 파이프라인으로 이 요소의 이미지 주소 하나를 고른다. */
    protected open fun pickUrl(element: Element): String? {
        for (name in ATTR_PRIORITY) {
            val value = element.attr(name)
            if (ComicUrls.isUsable(value)) return value.trim()
        }

        // 난독 속성: 이름은 모르지만 값이 이미지 주소처럼 생긴 `data-*`.
        for (attribute in element.attributes()) {
            val name = attribute.key.lowercase()
            if (!name.startsWith("data-")) continue
            if (name in NON_IMAGE_DATA_ATTRS) continue
            val value = attribute.value
            if (!ComicUrls.isUsable(value)) continue
            if (!ComicUrls.looksLikeImageValue(value)) continue
            return value.trim()
        }

        for (name in SRCSET_ATTRS) {
            val value = element.attr(name)
            if (value.isBlank()) continue
            val first = ComicUrls.firstSrcsetUrl(value)
            if (first != null && ComicUrls.isUsable(first)) return first
        }

        val src = element.attr("src")
        return if (ComicUrls.isUsable(src)) src.trim() else null
    }

    companion object {
        const val ID = "generic"

        /** 한 화에서 찾을 이미지 장수 상한(실수로 목록 전체를 긁지 않게). */
        const val MAX_IMAGES = 120

        private const val MAX_ANCESTOR_DEPTH = 8

        const val DEFAULT_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"

        const val DEFAULT_LANGUAGE = "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7"

        const val IMAGE_ACCEPT = "image/avif,image/webp,image/apng,image/*,*/*;q=0.8"

        /** 2단계: 알려진 지연 로딩 속성(우선순위 순). */
        private val ATTR_PRIORITY = listOf(
            "data-original",
            "data-lazy-src",
            "data-lazy",
            "data-echo",
            "data-src",
            "data-url",
            "data-original-src"
        )

        private val SRCSET_ATTRS = listOf("data-srcset", "srcset")

        /** 이미지 주소가 아닌 것이 확실한 `data-*`(번호·식별자·상태값). */
        private val NON_IMAGE_DATA_ATTRS = setOf(
            "data-id",
            "data-no",
            "data-num",
            "data-episode-no",
            "data-article-id",
            "data-index",
            "data-toggle",
            "data-target",
            "data-type",
            "data-width",
            "data-height",
            "data-srcset",
            "data-attribute",
            "data-csrf",
            "data-token",
            "data-lazy-loaded",
            "data-loaded",
            "data-original-set",
            "data-nonce"
        )

        const val CANDIDATE_SELECTOR =
            "img, [data-src], [data-original], [data-lazy-src], [data-lazy], [data-echo], [data-url], [data-original-src]"
    }
}
