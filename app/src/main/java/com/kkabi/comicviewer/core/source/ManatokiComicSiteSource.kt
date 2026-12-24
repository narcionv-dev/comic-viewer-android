package com.kkabi.comicviewer.core.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 마나토끼·뉴토끼 계열 전용 소스.
 *
 * 이 계열은 이미지 태그를 이렇게 쓴다.
 *
 * ```html
 * <script>var data_attribute = 'a1b2c3';</script>
 * <img src="/img/blank.gif" data-a1b2c3="/data/.../001.jpg">
 * <img src="/img/cang/loading.gif">          <!-- 자리표시자 -->
 * <div style="display:none"><img src="...">   <!-- 숨김(광고·예비 이미지) -->
 * ```
 *
 * 속성 이름이 페이지마다 바뀌므로 `data_attribute` 값을 먼저 읽어 `data-{값}`을 찾고,
 * 없으면 다른 `data-*` 중 값이 이미지 주소처럼 생긴 것을 쓴다. 자리표시자와 숨김은 뺀다.
 */
class ManatokiComicSiteSource : GenericComicSiteSource() {

    override val id: String = ID

    override val displayName: String get() = "마나토끼·뉴토끼"

    override val maxConcurrent: Int get() = 4

    /** 사이트 전체 요청은 1초에 4장까지만(차단을 피하려고 동시성과 함께 둔다). */
    override val maxPerSecond: Double get() = 4.0

    override fun canHandle(url: String): Boolean {
        val host = ComicUrls.host(url) ?: return false
        return host.matches(HOST_PATTERN)
    }

    /**
     * 게시판 주소(`board.php?bo_table=comic&wr_id=1234`)를 회차 주소(`/comic/1234`)로 바꾼다.
     * 이미 회차 주소면 정리만 한다.
     */
    override fun resolve(url: String): String {
        val normalized = ComicUrls.normalize(url) ?: return url.trim()
        val parsed = normalized.toHttpUrlOrNull() ?: return normalized
        val wrId = parsed.queryParameter("wr_id")?.trim().orEmpty()
        if (parsed.encodedPath.contains("board.php") && wrId.isNotEmpty() && wrId.all { it.isDigit() }) {
            return parsed.newBuilder()
                .encodedPath("/comic/$wrId")
                .query(null)
                .build()
                .toString()
        }
        return normalized
    }

    override fun extractPages(html: String, baseUrl: String): ComicPageExtraction {
        if (html.isEmpty()) return ComicPageExtraction(id, null, emptyList())
        val doc = Jsoup.parse(html, baseUrl)
        val hash = hashOf(html)
        val found = LinkedHashMap<String, ComicPageImage>(64)

        for (element in doc.select(GenericComicSiteSource.CANDIDATE_SELECTOR)) {
            if (found.size >= GenericComicSiteSource.MAX_IMAGES) break
            if (isHiddenImage(element)) continue
            val raw = pickManatokiUrl(element, hash) ?: continue
            if (isPlaceholder(raw)) continue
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
            put("User-Agent", GenericComicSiteSource.DEFAULT_USER_AGENT)
            put("Accept", GenericComicSiteSource.IMAGE_ACCEPT)
            put("Accept-Language", GenericComicSiteSource.DEFAULT_LANGUAGE)
            // 이미지 서버가 같은 사이트로 오는 요청만 받는 경우가 있어 Referer와 함께 표시한다.
            put("Sec-Fetch-Dest", "image")
            put("Sec-Fetch-Mode", "no-cors")
            put("Sec-Fetch-Site", "same-site")
        }
    )

    override fun browserRequirement(): BrowserRequirement = BrowserRequirement(
        mayNeedBrowser = true,
        reason = "adult_check_or_cloudflare",
        challengeMarkers = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS
    )

    /** `data_attribute : '해시'`에서 이 페이지의 이미지 속성 이름을 읽는다. 모르면 null. */
    private fun hashOf(html: String): String? =
        DATA_ATTRIBUTE.find(html)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }

    private fun pickManatokiUrl(element: Element, hash: String?): String? {
        if (hash != null) {
            val value = element.attr("data-$hash")
            if (ComicUrls.isUsable(value) && !isPlaceholder(value)) return value.trim()
        }
        return pickUrl(element, hash)
    }

    /** 이 계열이 쓰는 자리표시자(`/img/cang`, `blank.gif`)인지. */
    private fun isPlaceholder(raw: String): Boolean {
        if (raw.isBlank()) return true
        if (PLACEHOLDER_PATH.containsMatchIn(raw)) return true
        return false
    }

    companion object {
        const val ID = "manatoki"

        /** `manatoki123.com`, `newtoki123.net`, `toki12.com` 같은 호스트. */
        private val HOST_PATTERN = Regex(
            """(?:^|\.)(?:mana|new)?toki\d*\.(?:com|net|cc|tv|site|store|xyz|info)$""",
            RegexOption.IGNORE_CASE
        )

        private val DATA_ATTRIBUTE = Regex(
            """data_attribute\s*:\s*['"]([^'"]+)['"]""",
            RegexOption.IGNORE_CASE
        )

        private val PLACEHOLDER_PATH = Regex(
            """/img/cang|blank\.(gif|png)|spacer\.(gif|png)|loading\.(gif|png)""",
            RegexOption.IGNORE_CASE
        )
    }
}
