package com.kkabi.comicviewer.core.source

import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import kotlin.math.abs

/** `srcset` 후보 중 어떤 것을 고를지. */
enum class SrcsetStrategy {
    /** 첫 후보(기본 — 기존 동작과 같다). */
    FIRST,

    /** 해상도·폭이 가장 큰 후보. */
    HIGHEST,

    /** [maxWidth] 이하 후보 중 가장 큰 것(없으면 가장 작은 것). 서버 부하를 키우지 않기 위한 기본 상한 전략. */
    CAPPED
}

/** `srcset` 후보 하나. */
data class SrcsetCandidate(
    val url: String,
    val descriptor: String?,
    val width: Int?,
    val density: Double?
)

/** `srcset` 문자열을 해석한다(`url 1x, url 2x` · `url 400w, url 800w`). */
object SrcsetParser {

    /** 후보 목록으로 나눈다. 의미 없는 조각·`data:` 주소는 버린다. */
    fun parse(value: String): List<SrcsetCandidate> {
        if (value.isBlank()) return emptyList()
        val result = ArrayList<SrcsetCandidate>()
        for (part in splitCandidates(value)) {
            val tokens = part.trim().split(Regex("\\s+")).filter { it.isNotEmpty() }
            if (tokens.isEmpty()) continue
            val url = tokens[0]
            if (url.startsWith("data:", ignoreCase = true)) continue
            val descriptor = tokens.getOrNull(1)
            if (url.contains(",") && descriptor == null) continue
            result.add(candidateOf(url, descriptor))
        }
        return result
    }

    /** 전략에 따라 후보 주소 하나를 고른다. 고를 것이 없으면 null. */
    fun pick(
        value: String,
        strategy: SrcsetStrategy = SrcsetStrategy.FIRST,
        maxWidth: Int = DEFAULT_MAX_WIDTH
    ): String? {
        val candidates = parse(value)
        if (candidates.isEmpty()) return null
        return when (strategy) {
            SrcsetStrategy.FIRST -> candidates.first().url
            SrcsetStrategy.HIGHEST -> candidates.maxByOrNull { quality(it) }?.url ?: candidates.first().url
            SrcsetStrategy.CAPPED -> {
                val cap = maxWidth.coerceAtLeast(1)
                val withWidth = candidates.filter { it.width != null }
                if (withWidth.isNotEmpty()) {
                    withWidth.filter { it.width!! <= cap }.maxByOrNull { it.width!! }?.url
                        ?: withWidth.minByOrNull { it.width!! }?.url
                } else {
                    candidates.filter { (it.density ?: 1.0) <= 2.0 }.maxByOrNull { it.density ?: 1.0 }?.url
                        ?: candidates.first().url
                }
            }
        }
    }

    /** 후보 하나의 해상도 점수(폭 우선, 없으면 배율). */
    fun quality(candidate: SrcsetCandidate): Double = when {
        candidate.width != null -> candidate.width.toDouble()
        candidate.density != null -> candidate.density * 1000.0
        else -> 0.0
    }

    private fun candidateOf(url: String, descriptor: String?): SrcsetCandidate {
        val raw = descriptor?.trim()?.lowercase()
        val width = raw?.takeIf { it.endsWith("w") }?.dropLast(1)?.toIntOrNull()
        val density = raw?.takeIf { it.endsWith("x") }?.dropLast(1)?.toDoubleOrNull()
            ?: raw?.toDoubleOrNull()
        return SrcsetCandidate(url, descriptor, width, density)
    }

    /** 쉼표 앞뒤 공백을 경계로 나눈다(주소 안 쉼표를 최대한 보존). */
    private fun splitCandidates(value: String): List<String> {
        val out = ArrayList<String>()
        val current = StringBuilder()
        for (index in value.indices) {
            val ch = value[index]
            if (ch == ',') {
                val next = value.getOrNull(index + 1)
                if (next == null || next.isWhitespace()) {
                    out.add(current.toString())
                    current.setLength(0)
                    continue
                }
            }
            current.append(ch)
        }
        if (current.isNotEmpty()) out.add(current.toString())
        return out
    }

    const val DEFAULT_MAX_WIDTH = 1200
}

/**
 * 이미지 주소 탐색 설정.
 *
 * @property srcsetStrategy `srcset` 후보 선택 전략(기본: 첫 후보).
 * @property maxSrcsetWidth [SrcsetStrategy.CAPPED] 상한.
 * @property excludeHidden `display:none`·`hidden` 안의 이미지를 뺄지. 사이트에 따라 실제 이미지가
 *   숨김 안에 들어가는 곳이 있어 소스가 이 값을 바꿀 수 있다.
 */
data class ImageDiscoveryOptions(
    val attributePriority: List<String> = DEFAULT_ATTRIBUTE_PRIORITY,
    val includeDynamicDataAttributes: Boolean = true,
    val excludeHidden: Boolean = true,
    val srcsetStrategy: SrcsetStrategy = SrcsetStrategy.FIRST,
    val maxSrcsetWidth: Int = SrcsetParser.DEFAULT_MAX_WIDTH,
    val maxImages: Int = 120,
    val candidateSelector: String = DEFAULT_CANDIDATE_SELECTOR
) {
    companion object {
        /**
         * 기본 우선순위(위에서부터).
         * 1. data-pagespeed-lazy-src  2. data-src  3. data-srcset/srcset  4. data-aload
         * 5. data-original  6. data-lazy-src  7. src
         */
        val DEFAULT_ATTRIBUTE_PRIORITY: List<String> = listOf(
            "data-pagespeed-lazy-src",
            "data-src",
            "data-srcset",
            "data-aload",
            "data-original",
            "data-lazy-src",
            "src"
        )

        const val DEFAULT_CANDIDATE_SELECTOR =
            "img, [data-pagespeed-lazy-src], [data-src], [data-srcset], [data-aload], [data-original], " +
                "[data-lazy-src], [data-lazy], [data-echo], [data-url], [data-original-src]"
    }
}

/**
 * HTML에서 만화 이미지 주소를 찾는다.
 *
 * 한 속성만 믿지 않고 다음 순서로 본다.
 * 1. 지연 로딩 속성(기본 우선순위: data-pagespeed-lazy-src → data-src → data-srcset/srcset →
 *    data-aload → data-original → data-lazy-src → src). 자리표시자 값이면 그 속성은 건너뛴다.
 * 2. 페이지가 정한 랜덤 속성 키(`data_attribute = "xxxx"` 등)로 `data-xxxx`를 찾는다.
 * 3. 이름을 모르는 `data-*` 중 값이 이미지 주소처럼 생긴 것.
 * 4. `srcset`은 [SrcsetStrategy]에 따라 후보 하나를 고른다(문자열 전체를 주소로 쓰지 않는다).
 *
 * 자리표시자(`blank.gif`·`lazy_loading.gif`·`transparent.gif`·1x1 등)와 아이콘·로고·광고는 거르고,
 * `display:none`·`hidden` 안의 이미지는 [ImageDiscoveryOptions.excludeHidden]일 때 뺀다.
 * 상대 주소는 절대 주소로 바꾸고 순서를 유지한 채 중복을 없앤다.
 */
class ImageUrlDiscoverer(val options: ImageDiscoveryOptions = ImageDiscoveryOptions()) {

    /** [html]에서 이미지를 찾는다. */
    fun discover(html: String, baseUrl: String, sourceId: String): ComicPageExtraction {
        if (html.isEmpty()) return ComicPageExtraction(sourceId, null, emptyList())
        val doc = Jsoup.parse(html, baseUrl)
        val dynamicKey = dynamicAttributeKey(html)
        val found = LinkedHashMap<String, ComicPageImage>(64)
        for (element in doc.select(options.candidateSelector)) {
            if (found.size >= options.maxImages) break
            if (options.excludeHidden && isHidden(element)) continue
            val raw = pickUrl(element, dynamicKey) ?: continue
            val absolute = ComicUrls.absolute(baseUrl, raw) ?: continue
            if (ComicUrls.isPlaceholder(absolute) || ComicUrls.shouldSkip(absolute)) continue
            val key = ComicUrls.dedupeKey(absolute)
            if (found.containsKey(key)) continue
            found[key] = ComicPageImage(absolute, sourceId)
        }
        return ComicPageExtraction(sourceId, null, found.values.toList())
    }

    /**
     * 페이지 HTML에서 랜덤 `data-*` 속성 이름을 먼저 찾는다.
     * 예: `var data_attribute = 'a1b2c3';` → `a1b2c3`(그러면 `data-a1b2c3`를 본다).
     */
    fun dynamicAttributeKey(html: String): String? {
        if (html.isEmpty()) return null
        val match = DYNAMIC_KEY.find(html) ?: return null
        val key = match.groupValues[1].trim().removePrefix("data-")
        if (key.isEmpty() || key.length > 64) return null
        if (!key.all { it.isLetterOrDigit() || it == '_' || it == '-' }) return null
        return key
    }

    /** 요소 하나에서 이미지 주소 하나를 고른다. */
    fun pickUrl(element: Element, dynamicAttributeKey: String? = null): String? {
        var srcsetChecked = false
        // 1) 고정 우선순위(지연 로딩 속성 → srcset → … → src). 자리표시자 값은 건너뛰고 다음을 본다.
        for (name in options.attributePriority) {
            val lower = name.lowercase()
            if (lower == "src") continue
            if (lower == "srcset" || lower == "data-srcset") {
                if (!srcsetChecked) {
                    srcsetChecked = true
                    pickSrcsetUrl(element)?.let { return it }
                }
                continue
            }
            val value = element.attr(name)
            if (!ComicUrls.isUsable(value)) continue
            if (ComicUrls.isPlaceholder(value) || ComicUrls.shouldSkip(value)) continue
            return value.trim()
        }

        // 2) 페이지가 정한 랜덤 속성 키(data-xxxx).
        if (dynamicAttributeKey != null) {
            val value = element.attr("data-$dynamicAttributeKey")
            if (ComicUrls.isUsable(value) && !ComicUrls.isPlaceholder(value) && !ComicUrls.shouldSkip(value)) {
                return value.trim()
            }
        }

        // 3) 이름을 모르는 data-* 중 값이 이미지 주소처럼 생긴 것.
        if (options.includeDynamicDataAttributes) {
            for (attribute in element.attributes()) {
                val name = attribute.key.lowercase()
                if (!name.startsWith("data-")) continue
                if (name in NON_IMAGE_DATA_ATTRS) continue
                val value = attribute.value
                if (!ComicUrls.isUsable(value)) continue
                if (ComicUrls.isPlaceholder(value)) continue
                if (!ComicUrls.looksLikeImageValue(value)) continue
                return value.trim()
            }
        }

        // 4) 우선순위 목록에 srcset 자리가 없었다면 여기서 본다.
        if (!srcsetChecked) pickSrcsetUrl(element)?.let { return it }

        // 5) 마지막으로 src.
        val src = element.attr("src")
        if (ComicUrls.isUsable(src) && !ComicUrls.isPlaceholder(src) && !ComicUrls.shouldSkip(src)) {
            return src.trim()
        }
        return null
    }

    private fun pickSrcsetUrl(element: Element): String? {
        for (name in SRCSET_ATTRS) {
            val value = element.attr(name)
            if (value.isBlank()) continue
            val picked = SrcsetParser.pick(value, options.srcsetStrategy, options.maxSrcsetWidth)
            if (picked != null && ComicUrls.isUsable(picked) &&
                !ComicUrls.isPlaceholder(picked) && !ComicUrls.shouldSkip(picked)
            ) {
                return picked.trim()
            }
        }
        return null
    }

    /** 이 요소가 숨겨져 있거나 실질적으로 보이지 않는지(`display:none`, `hidden`, 1~2px). */
    fun isHidden(element: Element): Boolean {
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

    companion object {
        private const val MAX_ANCESTOR_DEPTH = 8

        private val SRCSET_ATTRS = listOf("data-srcset", "srcset")

        /** 페이지 설정에서 랜덤 data-* 속성 키를 찾는 패턴(`data_attribute = 'xxxx'`). */
        private val DYNAMIC_KEY = Regex(
            """(?:data_attribute|data-attr|lazy_attr|img_attr|data_attr)\s*[:=]\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )

        /** 이미지 주소가 아닌 것이 확실한 `data-*`(번호·식별자·상태값). */
        private val NON_IMAGE_DATA_ATTRS = setOf(
            "data-id", "data-no", "data-num", "data-episode-no", "data-article-id", "data-index",
            "data-toggle", "data-target", "data-type", "data-width", "data-height", "data-srcset",
            "data-attribute", "data-attr", "data-csrf", "data-token", "data-lazy-loaded",
            "data-loaded", "data-original-set", "data-nonce"
        )
    }
}

/** srcset 후보를 비교할 때 쓰는 작은 도우미(테스트·디버그용). */
internal fun SrcsetCandidate.densityOrOne(): Double = density ?: width?.let { abs(it).toDouble() / 1000.0 } ?: 1.0
