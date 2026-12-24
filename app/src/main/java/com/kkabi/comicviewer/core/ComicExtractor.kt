package com.kkabi.comicviewer.core

import com.kkabi.comicviewer.core.download.CookieBridge
import com.kkabi.comicviewer.core.error.ClassifiedError
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.parser.ParseOutcome
import com.kkabi.comicviewer.core.parser.SiteParserRegistry
import com.kkabi.comicviewer.core.parser.extractImageUrlsBlocking
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import com.kkabi.comicviewer.localapi.ApiSettings
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * 페이지를 열거나 이미지를 찾지 못했을 때 던진다. message는 사용자에게 그대로 보여 줄 수 있는 문장이다.
 * P0-2 분류([viewerError])를 함께 들고 있어 화면(까바)이 원인별 안내·재시도를 고를 수 있다.
 */
class ComicExtractException(
    message: String,
    override val viewerError: ViewerError = ErrorClassifier.fromMessage(message)
) : Exception(message), ClassifiedError

/** [ComicExtractor.parsePage]의 결과. 이미지 주소는 모두 절대 주소다. */
data class ParsedPage(
    val title: String,
    val images: List<String>,
    val prevUrl: String?,
    val nextUrl: String?,
    /** 페이지에서 찾은 작품명. 찾지 못하면 null(그때는 [SeriesInfo]가 제목·주소로 짐작한다). */
    val seriesTitle: String? = null,
    /** 작품을 구분하는 키(보통 작품 목록 주소에서 만든다). 찾지 못하면 null. */
    val seriesKey: String? = null
)

/**
 * 웹 만화 페이지 하나를 열어 제목·이미지 목록·이전화/다음화 주소를 뽑아낸다.
 *
 * 기존 미니앱(`mini-apps/web-comic-viewer/app.py`)의 추출 로직을 안드로이드로 옮긴 것으로,
 * - 일반 `<img>` 태그(지연 로딩 속성 포함)
 * - 스크립트에 이미지 목록을 심어 두는 뷰어(`const urls = "...", folder, folder2, parentId, id`)
 * 두 가지 방식을 모두 처리한다.
 */
class ComicExtractor(
    private val client: OkHttpClient = defaultClient(),
    /** 사이트별 추출 규칙. 주소에 맞는 소스가 없으면 범용 소스가 맡는다. */
    private val registry: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default(),
    /** 브라우저가 이미 통과한 세션(없으면 익명 요청). */
    private val cookieBridge: CookieBridge = CookieBridge.None,
    /** P0-2 재시도 정책(기본: 최대 3번 시도, 300ms→800ms). */
    private val retryPolicy: RetryPolicy = RetryPolicy.viewer(),
    /** P1 3사 통합 파서(쿡마나·kmana·마루마루). 맞는 파서가 있으면 그쪽이 먼저 맡는다. */
    private val siteParsers: SiteParserRegistry = SiteParserRegistry.default()
) {

    /**
     * [rawUrl]을 열어 [ComicChapter]를 만든다. 네트워크 작업이므로 IO 스레드에서 호출한다.
     *
     * 분류([ComicExtractException.viewerError])가 재시도 가능하다고 한 실패(연결·시간 초과·429·일부 5xx)는
     * [retryPolicy]에 따라 잠깐 쉬었다가 최대 [RetryPolicy.maxAttempts]번까지 다시 시도한다.
     * 403/404·캡차/로그인·파싱 실패처럼 다시 해도 달라지지 않는 실패는 곧바로 던진다.
     */
    fun extract(rawUrl: String): ComicChapter {
        val url = normalizeUrl(rawUrl)
        // P1 3사 파서가 맡는 주소는 파서의 PageFetcher가 RetryPolicy.viewer()로 이미 재시도한다(이중 재시도 금지).
        if (siteParsers.parserFor(url) != null) return extractWithParser(url)
        var attempt = 0
        while (true) {
            try {
                return extractOnce(url)
            } catch (e: ComicExtractException) {
                val error = e.viewerError
                val attemptsDone = attempt + 1
                if (!retryPolicy.shouldRetry(error, attemptsDone)) throw e
                attempt = attemptsDone
                val wait = retryPolicy.delayFor(error, attempt) ?: 0L
                if (wait > 0L) {
                    try {
                        Thread.sleep(wait)
                    } catch (interrupted: InterruptedException) {
                        Thread.currentThread().interrupt()
                        throw e
                    }
                }
            }
        }
    }

    /** P1 3사 파서로 회차를 연다. 실패 분류를 [ComicExtractException.viewerError]에 그대로 싣는다. */
    private fun extractWithParser(url: String): ComicChapter {
        return when (val outcome = siteParsers.extractImageUrlsBlocking(url)) {
            is ParseOutcome.Failure -> throw ComicExtractException(parserErrorMessage(outcome.error), outcome.error)
            is ParseOutcome.Success -> {
                val value = outcome.value
                if (value.images.isEmpty()) {
                    throw ComicExtractException(
                        "이 페이지에서 불러올 수 있는 이미지를 찾지 못했어요.",
                        ErrorClassifier.parseOrEmpty(url = value.pageUrl, causeCode = "NO_IMAGES")
                    )
                }
                ComicChapter(
                    title = value.title?.takeIf { it.isNotBlank() } ?: "만화 보기",
                    url = value.pageUrl,
                    prevUrl = value.prevUrl,
                    nextUrl = value.nextUrl,
                    images = value.images.map { ComicImage(it.url, it.referer ?: value.pageUrl) },
                    seriesTitle = value.seriesTitle,
                    seriesKey = value.seriesKey
                )
            }
        }
    }

    private fun parserErrorMessage(error: ViewerError): String = when (error.category) {
        ViewerErrorCategory.CONNECTION_FAILED -> "사이트에 연결하지 못했어요."
        ViewerErrorCategory.TIMEOUT -> "페이지 응답이 너무 늦어요."
        ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED -> "사이트가 요청을 제한했거나 차단했어요."
        ViewerErrorCategory.AUTH_OR_CAPTCHA -> "로그인 또는 사람 확인이 필요해요."
        ViewerErrorCategory.UNSUPPORTED_SITE -> "지원하지 않는 사이트예요."
        ViewerErrorCategory.SERVER_ERROR -> "사이트 서버가 잠시 응답하지 못해요 (HTTP ${error.httpStatus ?: 500})."
        ViewerErrorCategory.PARSE_OR_EMPTY -> "이 페이지에서 불러올 수 있는 이미지를 찾지 못했어요."
        ViewerErrorCategory.NOT_FOUND -> "페이지를 찾지 못했어요 (HTTP ${error.httpStatus ?: 404})."
        ViewerErrorCategory.UNKNOWN -> "페이지를 열지 못했어요."
    }

    /** [extract]의 한 번의 시도. 실패는 분류([ViewerError])를 붙인 [ComicExtractException]으로 알린다. */
    private fun extractOnce(rawUrl: String): ComicChapter {
        val resolved = registry.resolve(rawUrl)
        val source = registry.forUrl(resolved)
        // 사용자가 바꾼 쿡마나·K만화 주소가 있으면 회차·작품 링크만 그 주소로 치환한다(경로·쿼리 유지).
        val url = ApiSettings.comicPageUrl(resolved)
        val builder = Request.Builder().url(url)
        // 소스가 아는 헤더(UA·언어)를 먼저 싣고, 페이지 요청에 맞게 Accept만 HTML로 바꾼다.
        for ((name, value) in source.buildRequest(url).headers) {
            if (name.equals("Referer", true) || name.equals("Accept", true)) continue
            if (value.isNotBlank()) builder.header(name, value)
        }
        builder.header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        cookieBridge.cookieFor(url.toHttpUrlOrNull()?.host.orEmpty())
            ?.takeIf { it.isNotBlank() }
            ?.let { builder.header("Cookie", it) }
        val request = builder.build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw ComicExtractException(
                "페이지를 열지 못했어요: ${e.message}",
                ErrorClassifier.classifyThrowable(e, url = url, retryPolicy = retryPolicy)
            )
        }

        response.use { resp ->
            val finalUrl = resp.request.url.toString()
            if (!resp.isSuccessful) {
                val hint = runCatching { resp.peekBody(ERROR_BODY_HINT_BYTES).string() }.getOrDefault("")
                val viewerError = ErrorClassifier.classifyHttp(
                    statusCode = resp.code,
                    url = finalUrl,
                    retryAfterMillis = ErrorClassifier.parseRetryAfter(
                        resp.header("Retry-After"),
                        maxMillis = retryPolicy.maxSuggestedWaitMs
                    ),
                    bodyHint = hint,
                    retryPolicy = retryPolicy,
                    isCloudflare = resp.header("Server")?.contains("cloudflare", ignoreCase = true) == true
                )
                throw ComicExtractException("페이지를 열지 못했어요 (HTTP ${resp.code})", viewerError)
            }
            val contentType = resp.header("Content-Type").orEmpty()

            // 주소 자체가 이미지인 경우
            if (contentType.startsWith("image/", ignoreCase = true)) {
                return ComicChapter(
                    title = "이미지 보기",
                    url = finalUrl,
                    images = listOf(ComicImage(finalUrl, finalUrl))
                )
            }

            val body = resp.body ?: throw ComicExtractException(
                "페이지 내용을 읽지 못했어요.",
                ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "EMPTY_BODY", retryPolicy = retryPolicy)
            )
            val bytes = try {
                body.bytes()
            } catch (e: IOException) {
                throw ComicExtractException(
                    "페이지 내용을 읽지 못했어요: ${e.message}",
                    ErrorClassifier.classifyThrowable(e, url = finalUrl, retryPolicy = retryPolicy)
                )
            }
            if (bytes.size > MAX_HTML_BYTES) {
                throw ComicExtractException(
                    "페이지가 너무 커서 열지 못했어요.",
                    ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "TOO_LARGE", retryPolicy = retryPolicy)
                )
            }

            val html = decode(bytes, body.contentType())
            val dns = if (scriptUrlList(html) != null) resolveViewerDns(finalUrl) else DEFAULT_DNS1 to DEFAULT_DNS2
            val parsed = parsePage(html, finalUrl, dns.first, dns.second, registry)

            if (parsed.images.isEmpty()) {
                throw ComicExtractException(
                    "이 페이지에서 불러올 수 있는 이미지를 찾지 못했어요.",
                    ErrorClassifier.classifyHtml(
                        html = html,
                        url = finalUrl,
                        retryPolicy = retryPolicy,
                        fallbackCauseCode = "NO_IMAGES"
                    )
                )
            }

            return ComicChapter(
                title = parsed.title,
                url = finalUrl,
                prevUrl = parsed.prevUrl,
                nextUrl = parsed.nextUrl,
                images = parsed.images.map { ComicImage(it, finalUrl) },
                seriesTitle = parsed.seriesTitle,
                seriesKey = parsed.seriesKey
            )
        }
    }

    companion object {
        /** 사이트들이 모바일 브라우저가 아니면 다른 페이지를 주는 경우가 많아 모바일 UA를 쓴다. */
        const val UA =
            "Mozilla/5.0 (Linux; Android 14; SM-S928N) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/126.0.0.0 Mobile Safari/537.36"

        const val DEFAULT_DNS1 = "https://www.11angle.net"
        const val DEFAULT_DNS2 = "https://www.pl3040.com"

        private const val MAX_HTML_BYTES = 2 * 1024 * 1024
        private const val ERROR_BODY_HINT_BYTES = 16L * 1024
        private const val MAX_IMAGES = 120

        /**
         * 광고·아이콘·로고처럼 만화 이미지가 아닌 것들을 거른다.
         *
         * `icon-`은 경로 조각의 시작(`/icon-full-screen.png`, `_icon-x.png`)일 때만 거르고,
         * `290x125`는 쿡마나 상세 페이지의 광고 배너 크기 파일 이름이다. 실제 만화 이미지 경로
         *(`/kr/...`)는 이 패턴에 걸리지 않는다.
         */
        val SKIP_PATTERNS = Regex(
            "(favicon|logo|avatar|profile|emoji|emoticon|sticker|badge|button|arrow|spinner|loading|" +
                "banner|adserver|doubleclick|googlesyndication|1x1|pixel|blank\\.gif|spacer|" +
                "(?:^|[/_\\-])icon-|290x125|angle777899\\.com|live-008\\.com|\\.svg(\\?|$))",
            RegexOption.IGNORE_CASE
        )

        private val URLS_RE = Regex("""\bconst\s+urls\s*=\s*["']([^"']+)["']""")
        private val META_CHARSET = Regex("""charset\s*=\s*["']?([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)
        private val WHITESPACE = Regex("""\s+""")

        private val DETAIL_PREV = Regex(
            """<a[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bprev\b[^"]*"[^>]*data-id="([^"]*)"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_PREV_REVERSED = Regex(
            """<a[^>]*data-id="([^"]*)"[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bprev\b[^"]*"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_NEXT = Regex(
            """<a[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bnext\b[^"]*"[^>]*data-id="([^"]*)"""",
            RegexOption.IGNORE_CASE
        )
        private val DETAIL_NEXT_REVERSED = Regex(
            """<a[^>]*data-id="([^"]*)"[^>]*class="[^"]*\bmDetailRouteSwitch\b[^"]*\bnext\b[^"]*"""",
            RegexOption.IGNORE_CASE
        )

        private val PREV_LABELS = setOf("이전화", "이전 화", "이전", "prev", "previous")
        private val NEXT_LABELS = setOf("다음화", "다음 화", "다음", "next")

        /** 작품명이 들어 있는 메타 태그(이름). 사이트마다 조금씩 달라 몇 개를 함께 본다. */
        private val SERIES_META = listOf("og:novel:book_name", "og:novel:series_name", "book_name", "series_name")

        /** 작품 목록·시리즈 주소의 첫 조각. */
        private val SERIES_LIST_SEGMENTS = setOf("list", "series", "book", "books", "title", "toon", "webtoon", "category")

        /** 작품명이 아니라 "목록으로" 같은 안내 글자인 링크. */
        private val GENERIC_LINK_LABELS = setOf(
            "목록", "리스트", "list", "more", "더보기", "홈", "home", "전체", "all", "이전화", "다음화", "prev", "next"
        )

        /**
         * 만화 사이트는 느릴 때가 있어 넉넉히 잡되, 한 번의 호출이 영영 끝나지 않게 [callTimeout]으로 상한을 둔다.
         * 회선이 잠깐 끊긴 경우는 [OkHttpClient]가 스스로 한 번 더 시도한다.
         */
        fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .callTimeout(25, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()

        /** 사용자가 넣은 주소를 정리한다. 스킴이 없으면 https로 붙인다. */
        fun normalizeUrl(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) {
                throw ComicExtractException(
                    "인터넷 주소를 입력해 주세요.",
                    ErrorClassifier.unsupportedSite(causeCode = "EMPTY_URL")
                )
            }
            val withScheme =
                if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
                else "https://$trimmed"
            val parsed = withScheme.toHttpUrlOrNull()
                ?: throw ComicExtractException(
                    "인터넷 주소를 확인해 주세요: $raw",
                    ErrorClassifier.unsupportedSite(url = trimmed, causeCode = "INVALID_URL")
                )
            return parsed.toString()
        }

        /** 상대 주소를 [base] 기준 절대 주소로 바꾼다. http(s)가 아니면 null. */
        fun absoluteUrl(base: String, ref: String): String? {
            val trimmed = ref.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
            val baseUrl = base.toHttpUrlOrNull() ?: return null
            return baseUrl.resolve(trimmed)?.toString()
        }

        /**
         * HTML만으로 제목·이미지·이전/다음 주소를 뽑는다. 네트워크를 타지 않아 단위 테스트에서 그대로 쓴다.
         * [dns1], [dns2]는 스크립트형 뷰어가 이미지 서버로 쓰는 주소다(config.js에서 읽어 온 값).
         */
        fun parsePage(
            html: String,
            finalUrl: String,
            dns1: String = DEFAULT_DNS1,
            dns2: String = DEFAULT_DNS2,
            registry: ComicSiteSourceRegistry = ComicSiteSourceRegistry.default()
        ): ParsedPage {
            val doc = Jsoup.parse(html, finalUrl)
            var title = doc.title().replace(WHITESPACE, " ").trim().ifEmpty { finalUrl }

            val seen = LinkedHashSet<String>()
            val candidates = ArrayList<String>()

            fun addAbsolute(abs: String) {
                if (candidates.size >= MAX_IMAGES) return
                if (!abs.startsWith("http://", true) && !abs.startsWith("https://", true)) return
                if (SKIP_PATTERNS.containsMatchIn(abs)) return
                if (seen.add(abs)) candidates.add(abs)
            }

            // 1) 스크립트에 이미지 목록을 심어 두는 뷰어
            val urlsMatch = scriptUrlList(html)
            if (urlsMatch != null) {
                val toonTitle = jsVar(html, "toonTitle")
                if (toonTitle.isNotBlank()) title = toonTitle

                val folder = jsVar(html, "folder")
                val folder2 = jsVar(html, "folder2")
                val parentId = jsVar(html, "parentId")
                val episodeId = jsVar(html, "id")

                for (item in urlsMatch.split(",")) {
                    val name = item.trim()
                    if (name.isEmpty()) continue
                    val abs = when {
                        folder2.isNotEmpty() ->
                            "$dns2/kr/${folder2.substringBefore("/")}/$parentId/$episodeId/${name.substringAfterLast("/")}"
                        folder.isNotEmpty() ->
                            "$dns1/image_pst-123/$folder/$parentId/$name"
                        else ->
                            "$dns1/toon_pst-123/$name"
                    }
                    if (candidates.size < MAX_IMAGES && seen.add(abs)) candidates.add(abs)
                }
            }

            // 2) 사이트 소스의 파이프라인 — 난독 data-* → 지연 로딩 속성 → srcset → src,
            //    숨김·자리표시자 제외, 상대 주소 절대화, 중복 제거. 전용 소스가 없으면 범용 소스가 맡는다.
            val extracted = registry.extractPages(html, finalUrl)
            for (image in extracted.images) {
                if (candidates.size >= MAX_IMAGES) break
                addAbsolute(image.url)
            }

            // 3) 이미지가 하나도 없으면 og:image / twitter:image로 한 번 더 시도
            if (candidates.isEmpty()) {
                val og = doc.select("meta").firstOrNull {
                    it.attr("property").equals("og:image", true) || it.attr("name").equals("og:image", true) ||
                        it.attr("name").equals("twitter:image", true)
                }?.attr("content")
                if (!og.isNullOrBlank()) {
                    val abs = absoluteUrl(finalUrl, og)
                    if (abs != null) addAbsolute(abs)
                }
            }

            // 4) 이전화 / 다음화
            var prevUrl: String? = null
            var nextUrl: String? = null

            if (urlsMatch != null) {
                val parentId = jsVar(html, "parentId")
                if (parentId.isNotEmpty()) {
                    detailId(DETAIL_PREV, DETAIL_PREV_REVERSED, html)?.let { id ->
                        prevUrl = absoluteUrl(finalUrl, "/detail/$parentId/$id")
                    }
                    detailId(DETAIL_NEXT, DETAIL_NEXT_REVERSED, html)?.let { id ->
                        nextUrl = absoluteUrl(finalUrl, "/detail/$parentId/$id")
                    }
                }
            }

            if (prevUrl == null || nextUrl == null) {
                for (a in doc.select("a[href]")) {
                    if (prevUrl != null && nextUrl != null) break
                    val href = a.attr("href")
                    if (href.isBlank() || href.startsWith("javascript:", true) || href.startsWith("#")) continue
                    val abs = absoluteUrl(finalUrl, href) ?: continue
                    val rels = a.attr("rel").lowercase().split(Regex("""\s+""")).toSet()
                    val label = a.text().trim().lowercase()
                    if (prevUrl == null && ("prev" in rels || label in PREV_LABELS)) {
                        prevUrl = abs
                    } else if (nextUrl == null && ("next" in rels || label in NEXT_LABELS)) {
                        nextUrl = abs
                    }
                }
            }

            val series = findSeries(doc, finalUrl, title)

            return ParsedPage(
                title = title.take(80),
                images = candidates,
                prevUrl = prevUrl,
                nextUrl = nextUrl,
                seriesTitle = series.title,
                seriesKey = series.key
            )
        }

        /**
         * 이 화가 속한 작품을 페이지에서 찾는다.
         *
         * 1. 작품 정보 메타 태그(`og:novel:book_name` 등)
         * 2. 작품 목록으로 돌아가는 링크(작품명이 링크 글자에 있는 경우가 많다)
         *
         * 둘 다 없으면 (null, null)이고, 저장할 때 [SeriesInfo]가 제목·주소로 짐작한다.
         */
        private fun findSeries(doc: org.jsoup.nodes.Document, finalUrl: String, chapterTitle: String): SeriesOnPage {
            for (name in SERIES_META) {
                val content = doc.select("meta").firstOrNull {
                    it.attr("property").equals(name, true) || it.attr("name").equals(name, true)
                }?.attr("content")?.replace(WHITESPACE, " ")?.trim()
                if (!content.isNullOrBlank()) {
                    val listUrl = listUrlOf(doc, finalUrl) ?: finalUrl
                    return SeriesOnPage(content.take(80), SeriesInfo.keyFromUrl(listUrl))
                }
            }

            var key: String? = null
            for (a in doc.select("a[href]")) {
                val href = a.attr("href")
                if (href.isBlank() || href.startsWith("javascript:", true) || href.startsWith("#")) continue
                val abs = absoluteUrl(finalUrl, href) ?: continue
                if (!looksLikeSeriesList(abs)) continue
                val text = a.text().replace(WHITESPACE, " ").trim()
                if (key == null) key = SeriesInfo.keyFromUrl(abs)
                if (text.length in 2..60 && text.lowercase() !in GENERIC_LINK_LABELS && text != chapterTitle.trim()) {
                    return SeriesOnPage(text, SeriesInfo.keyFromUrl(abs))
                }
            }
            return SeriesOnPage(null, key)
        }

        /** 작품 목록·시리즈 주소처럼 생겼는지. `/list/12`, `/series/abc`, `/detail/1234`, `/book/7` 같은 주소. */
        private fun looksLikeSeriesList(url: String): Boolean {
            val parsed = url.toHttpUrlOrNull() ?: return false
            val segments = parsed.pathSegments.filter { it.isNotEmpty() }
            if (segments.isEmpty()) return false
            val head = segments.first().substringBefore('.').lowercase()
            if (head in SERIES_LIST_SEGMENTS) return true
            // `/detail/{작품번호}`(회차 번호가 붙지 않은 주소)도 작품 목록이다.
            return head == "detail" && segments.size == 2 && segments[1].all { it.isDigit() }
        }

        /** 페이지에서 찾은 작품 목록 주소. 없으면 null. */
        private fun listUrlOf(doc: org.jsoup.nodes.Document, finalUrl: String): String? {
            for (a in doc.select("a[href]")) {
                val href = a.attr("href")
                if (href.isBlank() || href.startsWith("javascript:", true) || href.startsWith("#")) continue
                val abs = absoluteUrl(finalUrl, href) ?: continue
                if (looksLikeSeriesList(abs)) return abs
            }
            return null
        }

        /** [findSeries]의 결과. */
        private data class SeriesOnPage(val title: String?, val key: String?)

        private fun scriptUrlList(html: String): String? = URLS_RE.find(html)?.groupValues?.get(1)

        private fun jsVar(html: String, name: String): String {
            val re = Regex("""\bconst\s+${Regex.escape(name)}\s*=\s*["']([^"']*)["']""")
            return re.find(html)?.groupValues?.get(1)?.trim() ?: ""
        }

        private fun detailId(first: Regex, second: Regex, html: String): String? {
            val value = (first.find(html) ?: second.find(html))?.groupValues?.get(1)?.trim() ?: return null
            return value.ifEmpty { null }
        }

        private fun decode(bytes: ByteArray, mediaType: MediaType?): String {
            var charset: Charset? = mediaType?.charset()
            if (charset == null) {
                val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
                val name = META_CHARSET.find(head)?.groupValues?.get(1)
                if (!name.isNullOrBlank()) {
                    charset = runCatching { Charset.forName(name) }.getOrNull()
                }
            }
            return String(bytes, charset ?: Charsets.UTF_8)
        }
    }

    /** 스크립트형 뷰어의 이미지 서버 주소를 /js/config.js에서 읽는다. 실패하면 기본값. */
    private fun resolveViewerDns(pageUrl: String): Pair<String, String> {
        var dns1 = DEFAULT_DNS1
        var dns2 = DEFAULT_DNS2
        try {
            val cfgUrl = absoluteUrl(pageUrl, "/js/config.js") ?: return dns1 to dns2
            val request = Request.Builder()
                .url(cfgUrl)
                .header("User-Agent", UA)
                .header("Referer", pageUrl)
                .build()
            val txt = client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) return dns1 to dns2
                resp.body?.string().orEmpty()
            }
            Regex("""export\s+const\s+dnsSrc\s*=\s*["']([^"']+)["']""")
                .find(txt)?.groupValues?.get(1)?.let { value ->
                    absoluteUrl(pageUrl, value)?.trimEnd('/')?.let { dns1 = it }
                }
            Regex("""export\s+const\s+dnsSrc2\s*=\s*["']([^"']+)["']""")
                .find(txt)?.groupValues?.get(1)?.let { value ->
                    absoluteUrl(pageUrl, value)?.trimEnd('/')?.let { dns2 = it }
                }
        } catch (e: Exception) {
            // 기본 주소로 계속 진행한다.
        }
        return dns1 to dns2
    }
}
