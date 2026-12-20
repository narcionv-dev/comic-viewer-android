package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.ComicExtractor
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 마루마루 SPA의 HTML·스크립트·JSON·WebView DOM 문자열에서 이미지 URL을 뽑는 순수 함수 모음.
 *
 * 이미지 패턴: `https://{이미지서버}/webtoon/{작품ID}/{회차ID}/{해시}.webp`
 * (실측 이미지 확장자 webp 외에 jpg·jpeg·png·gif도 같은 경로 아래면 받는다).
 */
object MarumaruDomParser {

    const val MAX_IMAGES = 500

    private val IMAGE_URL = Regex(
        """(?:https?:)?//[^\s"'<>()\\]+?\.(?:webp|jpe?g|png|gif)(?:\?[^\s"'<>()\\]*)?""",
        RegexOption.IGNORE_CASE
    )
    private val RELATIVE_IMAGE = Regex(
        """/webtoon/\d{1,20}/\d{1,20}/[^\s"'<>()\\]+?\.(?:webp|jpe?g|png|gif)(?:\?[^\s"'<>()\\]*)?""",
        RegexOption.IGNORE_CASE
    )
    private val WEBTOON_PATH = Regex("""^/webtoon/(\d{1,20})/(\d{1,20})(?:/|$)""")
    private val QUOTED_API = Regex("""["']([^"'\s]{0,500}/api/[^"'\s]{0,500})["']""")

    private val API_INCLUDE = listOf("episode", "chapter", "webtoon", "image", "page", "viewer", "content")
    private val API_EXCLUDE = listOf(
        "comment", "login", "logout", "user", "collection", "history", "arcade",
        "community", "report", "search", "quest", "bookmark", "like", "notice", "event"
    )

    /** 회차 주소 `{origin}/webtoon/{작품ID}/{회차ID}`에서 경로 접두사 `/webtoon/{작품ID}/{회차ID}/`를 만든다. */
    fun imagePathPrefix(pageUrl: String): String? {
        val path = pageUrl.toHttpUrlOrNull()?.encodedPath ?: return null
        val match = WEBTOON_PATH.find(path) ?: return null
        return "/webtoon/${match.groupValues[1]}/${match.groupValues[2]}/"
    }

    /** 페이지 주소에서 (작품ID, 회차ID)를 뽑는다. */
    fun idsFromUrl(pageUrl: String): Pair<String, String>? {
        val path = pageUrl.toHttpUrlOrNull()?.encodedPath ?: return null
        val match = WEBTOON_PATH.find(path) ?: return null
        return match.groupValues[1] to match.groupValues[2]
    }

    /**
     * 텍스트(HTML·스크립트·JSON·DOM 이미지 목록)에서 Webtoon 이미지 주소를 순서대로 뽑는다.
     *
     * - JSON에서 흔한 `\/` 이스케이프를 먼저 편다.
     * - [imagePathPrefix]가 있으면 그 경로 아래 이미지만, 없으면 `/webtoon/{숫자}/{숫자}/` 아래만 받는다.
     * - 광고·아이콘·로고(`ComicExtractor.SKIP_PATTERNS`) 제외, 중복 제거(순서 유지).
     */
    fun parseImageUrls(
        text: String,
        pageUrl: String,
        imagePathPrefix: String? = null,
        limit: Int = MAX_IMAGES
    ): List<String> {
        if (text.isBlank()) return emptyList()
        val unfolded = if (text.contains("\\/")) text.replace("\\/", "/") else text
        val out = LinkedHashSet<String>()
        val baseOrigin = SiteHttp.originOf(pageUrl) ?: ""
        val baseScheme = pageUrl.toHttpUrlOrNull()?.scheme ?: "https"

        fun accept(raw: String) {
            if (out.size >= limit) return
            val absolute = when {
                raw.startsWith("//") -> "$baseScheme:$raw"
                raw.startsWith("/") -> baseOrigin + raw
                raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                else -> SiteHttp.absolute(pageUrl, raw) ?: return
            }
            val parsed = absolute.toHttpUrlOrNull() ?: return
            if (parsed.scheme != "http" && parsed.scheme != "https") return
            val path = parsed.encodedPath
            val underPrefix = if (!imagePathPrefix.isNullOrBlank()) {
                path.startsWith(imagePathPrefix)
            } else {
                WEBTOON_PATH.containsMatchIn(path)
            }
            if (!underPrefix) return
            if (ComicExtractor.SKIP_PATTERNS.containsMatchIn(absolute)) return
            out.add(absolute)
        }

        val absRanges = ArrayList<IntRange>()
        val tokens = ArrayList<Pair<Int, String>>()
        for (m in IMAGE_URL.findAll(unfolded)) {
            absRanges.add(m.range)
            tokens.add(m.range.first to m.value)
        }
        // 절대 주소 안에 들어 있는 `/webtoon/...` 상대 조각은 따로 세지 않는다.
        for (m in RELATIVE_IMAGE.findAll(unfolded)) {
            if (absRanges.any { it.first <= m.range.first && m.range.last <= it.last }) continue
            tokens.add(m.range.first to m.value)
        }
        tokens.sortBy { it.first }
        for ((_, token) in tokens) {
            accept(token)
            if (out.size >= limit) break
        }
        return out.toList()
    }

    /** `DynamicDomCollector`가 모은 이미지 주소 목록을 [parseImageUrls]와 같은 규칙으로 거른다. */
    fun filterImageUrls(
        urls: List<String>,
        pageUrl: String,
        imagePathPrefix: String? = null,
        limit: Int = MAX_IMAGES
    ): List<String> {
        val joined = urls.joinToString("\n")
        return parseImageUrls(joined, pageUrl, imagePathPrefix, limit)
    }

    /**
     * 페이지 스크립트가 호출하는 API 경로 후보를 찾는다(`fetch("/api/...")` · `axios.get("...")` 등).
     * 같은 사이트(호스트)의 `/api/` 경로만, 이미지·회차 관련 키워드가 있는 것만 남긴다.
     */
    fun findApiEndpoints(html: String, pageUrl: String, limit: Int = 2): List<String> {
        if (html.isBlank()) return emptyList()
        val origin = SiteHttp.originOf(pageUrl) ?: return emptyList()
        val out = LinkedHashSet<String>()
        for (m in QUOTED_API.findAll(html)) {
            if (out.size >= limit) break
            val raw = m.groupValues[1]
            val lower = raw.lowercase()
            if (API_INCLUDE.none { lower.contains(it) }) continue
            if (API_EXCLUDE.any { lower.contains(it) }) continue
            val absolute = when {
                raw.startsWith("//") -> pageUrl.toHttpUrlOrNull()?.scheme.let { scheme -> "${scheme ?: "https"}:$raw" }
                raw.startsWith("/") -> origin + raw
                raw.startsWith("http://", true) || raw.startsWith("https://", true) -> raw
                else -> continue
            }
            val parsed = absolute.toHttpUrlOrNull() ?: continue
            if (!SiteHttp.sameOrigin(origin, absolute)) continue
            out.add(parsed.toString())
        }
        return out.toList()
    }

    /**
     * JSON 응답에서 이미지 기준 주소(`imageBase`·`cdn` 등)와 상대 파일 이름 목록을 찾아 URL로 조립한다.
     * 실측되지 않은 필드는 보수적으로 다룬다(기준 주소가 없으면 페이지 origin을 쓰고 `/webtoon/{작품ID}/{회차ID}/` 아래일 때만).
     */
    fun parseJsonImageNames(jsonBody: String, pageUrl: String, workId: String?, episodeId: String?): List<String> {
        val root = runCatching { SiteJson.parse(jsonBody) }.getOrNull() ?: return emptyList()
        var base: String? = null
        val names = ArrayList<String>()

        fun scan(node: Any?, keyHint: String? = null) {
            when (node) {
                is Map<*, *> -> for ((rawKey, value) in node) {
                    val key = rawKey?.toString()?.lowercase().orEmpty()
                    when (value) {
                        is String -> {
                            if (base == null && value.startsWith("http") &&
                                key in setOf("imagebase", "imgbase", "imageurl", "imagedomain", "imageserver", "cdn", "baseurl")
                            ) {
                                base = value.trimEnd('/')
                            }
                        }
                        is List<*> -> {
                            if (key in setOf("images", "imageurls", "image_urls", "pages", "files", "list", "urls")) {
                                for (item in value) {
                                    val text = (item as? String)?.trim().orEmpty()
                                    if (text.isEmpty()) continue
                                    if (text.startsWith("http://", true) || text.startsWith("https://", true) || text.startsWith("//")) {
                                        names.add(text)
                                    } else if (text.length <= 200 && !text.contains(' ')) {
                                        names.add(text)
                                    }
                                }
                            } else for (item in value) scan(item, key)
                        }
                        else -> scan(value, key)
                    }
                }
                is List<*> -> for (item in node) scan(item, keyHint)
            }
        }
        scan(root)
        if (names.isEmpty()) return emptyList()
        val origin = SiteHttp.originOf(pageUrl) ?: return emptyList()
        val prefix = when {
            workId != null && episodeId != null -> "/webtoon/$workId/$episodeId/"
            else -> null
        }
        val baseOrOrigin = (base ?: origin).trimEnd('/')
        val out = LinkedHashSet<String>()
        for (name in names) {
            val url = when {
                name.startsWith("http://", true) || name.startsWith("https://", true) -> name
                name.startsWith("//") -> {
                    val scheme = pageUrl.toHttpUrlOrNull()?.scheme ?: "https"
                    "$scheme:$name"
                }
                name.startsWith("/") -> baseOrOrigin + name
                prefix != null -> baseOrOrigin + prefix + name
                else -> null
            } ?: continue
            val parsed = url.toHttpUrlOrNull() ?: continue
            if (parsed.scheme != "http" && parsed.scheme != "https") continue
            out.add(url)
        }
        return out.toList()
    }
}
