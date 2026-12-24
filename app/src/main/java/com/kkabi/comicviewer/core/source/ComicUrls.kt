package com.kkabi.comicviewer.core.source

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 만화 사이트 주소를 다루는 순수 함수 모음.
 *
 * 소스(추출기)와 다운로드 엔진이 같은 규칙으로 주소를 해석하도록 한 곳에 모았다.
 * 안드로이드 API를 타지 않으므로 `testDebugUnitTest`에서 그대로 검증한다.
 */
object ComicUrls {

    /** 이미지 파일처럼 보이는 확장자. 쿼리 문자열(`?v=1`)이 붙어도 인정한다. */
    private val IMAGE_EXTENSION = Regex(
        """\.(jpe?g|png|webp|gif|bmp|avif|jfif|pjpeg)(?:[?#].*)?$""",
        RegexOption.IGNORE_CASE
    )

    /** 로딩 자리표시자. 실제 그림이 아니라 나중에 스크립트가 채우는 1x1 투명 이미지다. */
    private val PLACEHOLDER = Regex(
        """(blank|spacer|transparent|pixel|loading|dummy)[-_.]?\d*\.(gif|png|jpe?g)|/img/cang""",
        RegexOption.IGNORE_CASE
    )

    /** 아이콘·로고·광고처럼 만화 이미지가 아닌 것. */
    private val SKIP = Regex(
        """(favicon|logo|avatar|profile|emoji|emoticon|sticker|badge|button|arrow|spinner|loading|""" +
            """banner|adserver|doubleclick|googlesyndication|1x1|pixel|\.svg(?:[?#]|$))""",
        RegexOption.IGNORE_CASE
    )

    /** 이미지 경로에 흔히 쓰이는 조각(확장자가 없는 주소를 이미지로 짐작할 때 쓴다). */
    private val IMAGE_PATH = Regex(
        """/(img|image|images|comic|toon|photo|photos|upload|uploads|data|file)/""",
        RegexOption.IGNORE_CASE
    )

    /** 캐시를 피하려고 붙는 쿼리 이름. 중복 판정에서는 빼고 본다. */
    private val CACHE_BUSTER_NAMES = setOf("v", "ver", "t", "ts", "time", "_", "_t", "rnd", "rand", "cache", "cb")

    /**
     * 사용자가 넣은 주소를 정리한다. 스킴이 없으면 https를 붙이고, 해석할 수 없으면 null.
     */
    fun normalize(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        if (trimmed.startsWith("data:", true) || trimmed.startsWith("javascript:", true)) return null
        val withScheme =
            if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
            else "https://$trimmed"
        return withScheme.toHttpUrlOrNull()?.toString()
    }

    /** 주소의 호스트(소문자). 해석할 수 없으면 null. */
    fun host(url: String): String? = url.trim().toHttpUrlOrNull()?.host?.lowercase()

    /** [ref]를 [base] 기준 절대 주소로. http(s)가 아니면 null. */
    fun absolute(base: String, ref: String): String? {
        val trimmed = ref.trim()
        if (!isUsable(trimmed)) return null
        val baseUrl = base.trim().toHttpUrlOrNull() ?: return null
        val resolved = baseUrl.resolve(trimmed) ?: return null
        if (resolved.scheme != "http" && resolved.scheme != "https") return null
        return resolved.toString()
    }

    /** 요청에 실을 수 있는 값인지(빈 값·data URI·자바스크립트·앵커 제외). */
    fun isUsable(value: String): Boolean {
        val trimmed = value.trim()
        if (trimmed.isEmpty()) return false
        if (trimmed.startsWith("data:", true)) return false
        if (trimmed.startsWith("javascript:", true)) return false
        if (trimmed.startsWith("#")) return false
        return true
    }

    /**
     * 이 값이 이미지 주소처럼 생겼는지. 속성 이름이 페이지마다 바뀌는 난독 사이트에서
     * `data-xxxx` 같은 속성을 골라내는 데 쓴다.
     */
    fun looksLikeImageValue(value: String): Boolean {
        if (!isUsable(value)) return false
        if (value.any { it.isWhitespace() }) return false
        if (IMAGE_EXTENSION.containsMatchIn(value)) return true
        return IMAGE_PATH.containsMatchIn(value) && value.length >= 6
    }

    /** 로딩 자리표시자(blank.gif 등)인지. */
    fun isPlaceholder(url: String): Boolean = PLACEHOLDER.containsMatchIn(url)

    /** 아이콘·로고·광고처럼 만화 이미지가 아닌 주소인지. */
    fun shouldSkip(url: String): Boolean = SKIP.containsMatchIn(url)

    /**
     * 같은 그림인지 판정하는 키. 호스트·경로는 그대로 두고, 캐시 방지용 쿼리만 뺀다.
     * 해석할 수 없는 주소는 공백을 없앤 원문을 쓴다.
     */
    fun dedupeKey(url: String): String {
        val parsed = url.trim().toHttpUrlOrNull() ?: return url.trim().replace(" ", "")
        val path = parsed.encodedPath
        val keptQuery = parsed.queryParameterNames
            .filterNot { it.lowercase() in CACHE_BUSTER_NAMES }
            .sorted()
            .joinToString("&") { name -> "$name=${parsed.queryParameter(name).orEmpty()}" }
        return buildString {
            append(parsed.host.lowercase())
            append(path)
            if (keptQuery.isNotEmpty()) append('?').append(keptQuery)
        }
    }

    /** `srcset` 값에서 첫 후보 주소만 뽑는다(`a.jpg 1x, b.jpg 2x` → `a.jpg`). */
    fun firstSrcsetUrl(value: String): String? {
        val first = value.split(',').firstOrNull()?.trim().orEmpty()
        if (first.isEmpty()) return null
        val url = first.substringBefore(' ').trim()
        return url.ifEmpty { null }
    }

    // ---------------------------------------------------------------- 주소 정규화(SDK 소스 공용)

    /** 추적용으로 붙는 쿼리(콘텐츠 식별과 무관하므로 정규화에서 뺀다). */
    private val TRACKING_QUERY_NAMES = setOf(
        "utm_source", "utm_medium", "utm_campaign", "utm_term", "utm_content",
        "fbclid", "gclid", "yclid", "igshid", "mc_cid", "mc_eid", "_ga", "ref", "referer"
    )

    /** 콘텐츠 식별에 쓰이는 쿼리 이름(지우지 않는다). */
    private val IDENTIFYING_QUERY_NAMES = setOf(
        "id", "no", "num", "idx", "wr_id", "bo_table", "work_id", "workid", "toon_id",
        "series_id", "episode_id", "episodeid", "chapter_id", "chapterid", "chapter", "ep",
        "part", "volume", "vol", "post", "seq", "page"
    )

    /**
     * 소스가 공유하는 URL 정규화.
     *
     * - 호스트 소문자·기본 포트 제거, 조각(`#…`) 제거
     * - `m.` / `mobile.` 호스트를 데스크톱 호스트로 통일
     * - 끝 슬래시 통일(루트 제외)
     * - 추적 쿼리(`utm_*`·`fbclid` 등)만 빼고 콘텐츠 식별 쿼리는 남긴다(이름 순).
     *
     * 해석할 수 없으면 null. 원래 문구 그대로 비교해야 하는 주소는 [normalize]를 쓴다.
     */
    fun canonicalize(
        url: String,
        dropTracking: Boolean = true,
        stripTrailingSlash: Boolean = true,
        unifyMobileHost: Boolean = true
    ): String? {
        val parsed = normalize(url)?.toHttpUrlOrNull() ?: return null
        var host = parsed.host.lowercase()
        if (unifyMobileHost) {
            val stripped = when {
                host.startsWith("m.") -> host.removePrefix("m.")
                host.startsWith("mobile.") -> host.removePrefix("mobile.")
                else -> host
            }
            if (stripped.contains('.')) host = stripped
        }
        var path = parsed.encodedPath
        if (stripTrailingSlash) path = path.trimEnd('/').ifEmpty { "/" }
        val queryNames = parsed.queryParameterNames
            .filterNot { dropTracking && it.lowercase() in TRACKING_QUERY_NAMES }
            .sorted()
        val builder = parsed.newBuilder()
            .host(host)
            .encodedPath(path)
            .fragment(null)
            .query(null)
        for (name in queryNames) {
            for (value in parsed.queryParameterValues(name)) builder.addQueryParameter(name, value)
        }
        return builder.build().toString()
    }

    /** 주소가 같은 리소스인지(정규화 비교). */
    fun sameResource(a: String, b: String): Boolean {
        val left = canonicalize(a) ?: a.trim()
        val right = canonicalize(b) ?: b.trim()
        return left == right
    }

    /**
     * 주소에서 작품 ID를 뽑는다(쿼리 `work_id` 계열·`/work/{id}/…` 꼴).
     * 찾지 못하면 null(호출부가 작품 주소 해시를 대신 쓴다).
     */
    fun workId(url: String): String? {
        val parsed = normalize(url)?.toHttpUrlOrNull() ?: return null
        for (name in WORK_ID_QUERIES) {
            parsed.queryParameter(name)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }
        val markerAt = segments.indexOfFirst { it.lowercase() in WORK_PATH_MARKERS }
        if (markerAt >= 0 && markerAt + 1 < segments.size) {
            val candidate = segments[markerAt + 1]
            // 뒤에 다른 조각이 더 있을 때만 작품 ID로 본다(`/comic/1234` 하나만 있으면 회차 주소일 수 있다).
            if (markerAt + 2 < segments.size && looksLikeId(candidate)) return candidate
        }
        return null
    }

    /**
     * 주소에서 회차 ID를 뽑는다(쿼리 `episode_id`·`wr_id` 계열, 또는 마지막 경로 조각).
     * 찾지 못하면 null.
     */
    fun episodeId(url: String): String? {
        val parsed = normalize(url)?.toHttpUrlOrNull() ?: return null
        for (name in EPISODE_ID_QUERIES) {
            parsed.queryParameter(name)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
        }
        val segments = parsed.pathSegments.filter { it.isNotEmpty() }
        val last = segments.lastOrNull() ?: return null
        val withoutExt = last.substringBefore('.')
        return if (looksLikeId(withoutExt)) withoutExt else null
    }

    private fun looksLikeId(value: String): Boolean =
        value.isNotBlank() && value.length <= 64 && value.all { it.isLetterOrDigit() || it == '-' || it == '_' }

    private val WORK_ID_QUERIES = listOf("work_id", "workId", "workid", "toon_id", "series_id", "book_id", "parent_id")
    private val EPISODE_ID_QUERIES = listOf(
        "episode_id", "episodeId", "episodeid", "chapter_id", "chapterId", "chapterid",
        "wr_id", "no", "num", "idx", "id", "ep"
    )
    private val WORK_PATH_MARKERS = setOf(
        "work", "works", "toon", "webtoon", "series", "comic", "book", "manga", "title"
    )
}
