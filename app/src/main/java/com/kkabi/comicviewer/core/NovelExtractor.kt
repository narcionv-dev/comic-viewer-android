package com.kkabi.comicviewer.core

import com.kkabi.comicviewer.core.error.ClassifiedError
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.RetryPolicy
import com.kkabi.comicviewer.core.error.ViewerError
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import java.io.IOException
import java.nio.charset.Charset
import java.util.concurrent.TimeUnit

/**
 * 웹소설 페이지를 열거나 본문을 찾지 못했을 때 던진다. message는 사용자에게 그대로 보여 줄 수 있는 문장이다.
 * P0-2 분류([viewerError])를 함께 들고 있어 화면(까바)이 원인별 안내·재시도를 고를 수 있다.
 */
class NovelExtractException(
    message: String,
    override val viewerError: ViewerError = ErrorClassifier.fromMessage(message)
) : Exception(message), ClassifiedError

/**
 * 웹소설 한 화의 HTML에서 제목·본문 문단·이전/다음 화 주소·작품명을 뽑는다.
 *
 * 만화 쪽 [ComicExtractor]와 같은 방식(OkHttp + Jsoup, 블로킹 함수)이고, 본문을 고르는 규칙만 다르다.
 *
 * 1. **사이트별 규칙**: 문피아·네이버 시리즈·카카오페이지·노벨피아·조아라처럼 구조가 알려진 사이트는
 *    [SITE_RULES]의 선택자를 먼저 쓴다(본문·제목·작품명·이전/다음 화).
 * 2. **일반 휴리스틱**: 규칙이 없거나 규칙이 맞지 않으면, 페이지 안의 컨테이너들 중
 *    `<p>`·`<br>`로 나뉜 줄이 많고 링크 글자 비율이 낮은 요소를 본문으로 고른다.
 *    고른 요소 안에서는 문단을 정규화하면서 광고 문구·"구독"·"댓글" 같은 화면 글자를 걷어 낸다.
 * 3. **실패**: 자바스크립트로만 본문을 그리는 페이지는 서버 원본 HTML에 본문이 없다.
 *    그때는 "이 사이트는 자동 추출을 지원하지 않아요."라는 문장으로 실패한다. 이런 사이트는
 *    앱 안 브라우저(WebView)가 그린 DOM을 [parseHtml]로 넣으면 열린다(원본을 다시 받지 않는다).
 *
 * 네트워크 작업이므로 IO 스레드에서 부른다. 일시적인 실패(연결·읽기 오류, HTTP 502/503/504)는
 * 잠깐 쉬었다가 최대 [MAX_RETRIES]번 다시 시도하고, 403/404 같은 4xx는 곧바로 실패한다.
 */
class NovelExtractor(
    private val client: OkHttpClient = defaultClient(),
    /** P0-2 재시도 정책(기본: 최대 3번 시도, 300ms→800ms). */
    private val retryPolicy: RetryPolicy = RetryPolicy.viewer()
) {

    /**
     * [rawUrl]의 화를 열어 [NovelChapter]를 만든다. 네트워크 작업이므로 IO 스레드에서 호출한다.
     *
     * 분류([NovelExtractException.viewerError])가 재시도 가능하다고 한 실패(연결·시간 초과·429·일부 5xx)는
     * [retryPolicy]에 따라 최대 [RetryPolicy.maxAttempts]번까지 다시 시도하고, 끝내 실패하면
     * 사용자에게 그대로 보여 줄 수 있는 한국어 `message`를 가진 [NovelExtractException]을 던진다.
     */
    fun extract(rawUrl: String): NovelChapter {
        val url = normalizeUrl(rawUrl)
        var attempt = 0
        while (true) {
            try {
                return extractOnce(url)
            } catch (e: NovelExtractException) {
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

    /**
     * 이미 받아 둔 HTML 문자열에서 화를 뽑는다. **네트워크를 타지 않는다.**
     *
     * 앱 안 브라우저(WebView)가 자바스크립트로 그린 뒤의 DOM(`document.documentElement.outerHTML`)을
     * [NovelRepository.loadChapter] 대신 이 길로 넣을 때 쓴다. 서버 원본에 본문이 없는 SPA 사이트도
     * 화면에 그려진 글자로 열린다. [parsePage]와 같은 규칙을 쓰되, 주소를 정리하고 본문 글자 수를
     * 확인하는 검사만 앞에 둔다.
     *
     * - [html]이 비었거나 너무 크면 [NovelExtractException].
     * - [url]이 잘못됐으면 [NovelExtractException](`normalizeUrl`이 던진다).
     * - 사이트 전용 소스가 있는 호스트(마루마루)면 [SITE_HAS_OWN_SOURCE_MESSAGE]로 실패한다.
     *   그런 사이트는 [NovelRepository.loadChapter]가 전용 소스로 열어 이전/다음 화·작품명까지 맞춘다.
     * - 본문을 찾지 못하거나 글자가 [MIN_BODY_CHARS]자보다 적으면 [NovelExtractException].
     *
     * 던지는 `message`는 사용자에게 그대로 보여 줄 수 있는 문장이다. 부르는 쪽(ui)은 이 실패를
     * "렌더링 DOM에서 못 뽑았다"로 보고 [NovelRepository.loadChapter]로 넘어가면 된다.
     */
    fun parseHtml(html: String, url: String): NovelChapter {
        val source = html.trim()
        if (source.isEmpty()) {
            throw NovelExtractException(
                "화면 내용을 읽지 못했어요.",
                ErrorClassifier.parseOrEmpty(url = url, causeCode = "EMPTY_HTML", retryPolicy = retryPolicy)
            )
        }
        if (source.length > MAX_RENDERED_HTML_CHARS) {
            throw NovelExtractException(
                "페이지가 너무 커서 열지 못했어요.",
                ErrorClassifier.parseOrEmpty(url = url, causeCode = "TOO_LARGE", retryPolicy = retryPolicy)
            )
        }
        val target = normalizeUrl(url)
        // 사이트 전용 소스가 있는 곳은 그 소스로 열어야 이전/다음 화·작품명이 맞는다(화면 DOM보다 정확하다).
        if (MarumaruUrls.isMarumaruHost(target.toHttpUrlOrNull()?.host.orEmpty())) {
            throw NovelExtractException(
                SITE_HAS_OWN_SOURCE_MESSAGE,
                ErrorClassifier.unsupportedSite(url = target, causeCode = "OWN_SOURCE")
            )
        }
        val chapter = parsePage(source, target)
        if (chapter.charCount < MIN_BODY_CHARS) {
            throw NovelExtractException(
                RENDERED_TOO_SHORT_MESSAGE,
                ErrorClassifier.parseOrEmpty(url = target, causeCode = "TOO_SHORT", retryPolicy = retryPolicy)
            )
        }
        return chapter
    }

    /** [extract]의 한 번의 시도. 실패는 분류([ViewerError])를 붙인 [NovelExtractException]으로 알린다. */
    private fun extractOnce(url: String): NovelChapter {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", UA)
            .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
            .header("Accept-Language", "ko-KR,ko;q=0.9,en-US;q=0.8,en;q=0.7")
            .build()

        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw NovelExtractException(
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
                throw NovelExtractException("페이지를 열지 못했어요 (HTTP ${resp.code})", viewerError)
            }
            val contentType = resp.header("Content-Type").orEmpty()
            if (contentType.startsWith("image/", ignoreCase = true)) {
                throw NovelExtractException(
                    "이미지 주소예요. 소설 화면의 주소를 넣어 주세요.",
                    ErrorClassifier.unsupportedSite(url = finalUrl, causeCode = "IMAGE_URL")
                )
            }

            val body = resp.body ?: throw NovelExtractException(
                "페이지 내용을 읽지 못했어요.",
                ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "EMPTY_BODY", retryPolicy = retryPolicy)
            )
            val bytes = try {
                body.bytes()
            } catch (e: IOException) {
                throw NovelExtractException(
                    "페이지 내용을 읽지 못했어요: ${e.message}",
                    ErrorClassifier.classifyThrowable(e, url = finalUrl, retryPolicy = retryPolicy)
                )
            }
            if (bytes.size > MAX_HTML_BYTES) {
                throw NovelExtractException(
                    "페이지가 너무 커서 열지 못했어요.",
                    ErrorClassifier.parseOrEmpty(finalUrl, causeCode = "TOO_LARGE", retryPolicy = retryPolicy)
                )
            }

            return parsePage(decode(bytes, body.contentType()), finalUrl)
        }
    }

    companion object {
        /** 사이트들이 모바일 브라우저가 아니면 다른 페이지를 주는 경우가 많아 모바일 UA를 쓴다. */
        const val UA = ComicExtractor.UA

        /** 일시적인 실패를 다시 시도하는 기본 최대 횟수(처음 시도 말고 추가로, [RetryPolicy.viewer]와 같은 값). */
        internal const val MAX_RETRIES = 2

        private const val ERROR_BODY_HINT_BYTES = 16L * 1024

        private const val MAX_HTML_BYTES = 3 * 1024 * 1024

        /**
         * 브라우저가 그려 둔 DOM은 광고·스크립트까지 담겨 원본보다 클 수 있어 글자 수로 따로 둔다.
         * (단위는 글자 수. 흔한 한국어 화면은 수십만 자로 끝나므로 이 상한에 걸리지 않는다.)
         */
        private const val MAX_RENDERED_HTML_CHARS = 6_000_000

        /** 본문으로 인정할 최소 글자 수(짧은 공지·안내 페이지를 본문으로 착각하지 않게). */
        private const val MIN_BODY_CHARS = 60

        /** 사이트 규칙으로 고른 컨테이너는 이 정도만 있어도 본문으로 본다(짧은 화도 있다). */
        private const val MIN_RULE_CHARS = 40

        private const val MAX_PARAGRAPHS = 4000

        /** 소설 화면의 주소가 아니라 목록·표지일 때의 안내에 쓰는 값. */
        private val WHITESPACE = Regex("""\s+""")

        private val META_CHARSET =
            Regex("""charset\s*=\s*["']?([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)

        /** 화 제목이 들어 있는 메타 태그(속성 이름). 사이트가 직접 적어 둔 값이라 가장 믿을 만하다. */
        private val CHAPTER_TITLE_META = listOf("og:novel:chapter_name")

        /** 화 제목을 짐작할 메타 태그(속성 이름). */
        private val TITLE_META = listOf("og:title", "twitter:title")

        /** 작품명이 들어 있는 메타 태그(속성 이름). 사이트마다 조금씩 달라 몇 개를 함께 본다. */
        private val SERIES_META =
            listOf("og:novel:book_name", "og:novel:series_name", "book_name", "series_name")

        private val PREV_LABELS = setOf("이전화", "이전 화", "이전", "prev", "previous", "◀", "‹")
        private val NEXT_LABELS = setOf("다음화", "다음 화", "다음", "next", "▶", "›")

        /** 작품 목록 주소의 첫 조각. */
        private val SERIES_LIST_SEGMENTS =
            setOf("list", "series", "book", "books", "title", "toon", "webtoon", "novel", "category")

        /** 작품명이 아니라 "목록으로" 같은 안내 글자인 링크. */
        private val GENERIC_LINK_LABELS = setOf(
            "목록", "리스트", "list", "more", "더보기", "홈", "home", "전체", "all",
            "이전화", "다음화", "이전", "다음", "prev", "next", "작품정보", "회차목록"
        )

        /** 본문 안에서 통째로 건너뛸 태그(스크립트·광고·입력 폼 등). */
        private val SKIP_TAGS = setOf(
            "script", "style", "noscript", "iframe", "ins", "object", "embed", "svg", "canvas",
            "form", "button", "select", "textarea", "input", "template", "video", "audio"
        )

        /** 문단이 나뉘는 블록 태그. 이 태그를 만나면 지금까지 모은 글자를 한 문단으로 끊는다. */
        private val BLOCK_TAGS = setOf(
            "p", "div", "section", "article", "header", "footer", "aside", "main", "li", "ul", "ol",
            "blockquote", "h1", "h2", "h3", "h4", "h5", "h6", "table", "tr", "td", "th", "pre",
            "figure", "figcaption", "hr", "dl", "dt", "dd"
        )

        /** 화면 틀(메뉴·머리·꼬리·사이드) 태그. 글이 아니라 화면 구조라 본문에서 뺀다. */
        private val JUNK_TAGS = setOf("nav", "header", "footer", "aside")

        /** 본문 후보로 볼 태그. */
        private val CANDIDATE_TAGS = setOf("div", "article", "section", "main", "td", "body")

        /** 화면 글자(광고·메뉴·댓글·공유)가 들어 있는 요소는 본문에서 뺀다. 복수형(`comments`)도 함께 본다. */
        private val JUNK_MARKER = Regex(
            """(^|[^a-z])(comment|reply|reple|cmt|advert|adsbygoogle|banner|recommend|sns|share|""" +
                """toolbar|pagination|paging|nav|menu|header|footer|sidebar|ranking|notice|popup|""" +
                """modal|subscribe|bookmark|event|quick)(s|es)?([^a-z]|$)""",
            RegexOption.IGNORE_CASE
        )

        /** 광고성 문구·저작권 안내처럼 본문이 아닌 줄. */
        private val AD_LINE = Regex(
            """^(?:\[?\s*(?:광고|ad|sponsored|쿠팡|제휴|파트너스)\s*\]?$|.*(?:쿠팡|제휴\s*마케팅|""" +
                """파트너스\s*활동|공동\s*구매|무단\s*(?:전재|복제|배포)|저작권자|ⓒ|copyright|""" +
                """all\s+rights\s+reserved|재배포\s*금지|불법\s*유통|신고\s*바랍니다))""",
            RegexOption.IGNORE_CASE
        )

        /** 숫자만 있는 줄(페이지 번호). */
        private val PAGE_NUMBER = Regex("""^\d{1,4}$""")

        /** 화면 글자와 똑같은 줄(버튼·탭 이름). */
        private val UI_LABELS = setOf(
            "구독", "구독하기", "구독중", "댓글", "댓글쓰기", "공유", "공유하기", "목록", "회차목록",
            "이전화", "다음화", "이전", "다음", "첫화", "마지막화", "top", "신고", "선호작",
            "작품정보", "더보기", "광고", "ad", "sponsored", "무료", "유료", "설정", "글자크기",
            "테마", "다크모드", "라이트모드", "로그인", "회원가입", "본문", "전체화", "정렬",
            "댓글 0", "댓글 1", "좋아요", "북마크", "보관함", "작가의말", "작가의 말", "매니저",
            "공지", "이벤트", "업데이트", "완결", "연재중", "무료화", "유료화", "바로보기"
        )

        /** 댓글 수가 붙은 화면 글자(`댓글 12`, `comment 3`). */
        private val COMMENT_COUNT = Regex("""^(?:댓글|리플|comment)\s*\d{0,5}$""", RegexOption.IGNORE_CASE)

        /** 화면 제목에 붙은 사이트 이름 꼬리를 떼는 구분자. */
        private val TITLE_TAIL = Regex("""\s*(?:::|\||-|–|—)\s*""")

        /** 사이트별 규칙. 호스트가 맞으면 아래 선택자를 먼저 쓴다(실패하면 휴리스틱으로 폴백). */
        internal val SITE_RULES = listOf(
            NovelSiteRule(
                name = "문피아",
                hosts = listOf("munpia.com"),
                content = listOf(".tcontent", "#novel_content", "div.novel_content", "div#contents .content", "div.content"),
                title = listOf(".title_subject", "h1.title"),
                series = listOf(".title_subject a", "h1.title a"),
                prev = listOf("a.prev", "a[rel=prev]", ".btn_prev a"),
                next = listOf("a.next", "a[rel=next]", ".btn_next a")
            ),
            NovelSiteRule(
                name = "네이버 시리즈",
                hosts = listOf("series.naver.com"),
                content = listOf("div.se-viewer", "div#novel_content", "div.viewer_contents", "div#content"),
                title = listOf("h2.title", ".se_title", "span.title"),
                series = listOf("a.end_head", "a[href*='productNo']"),
                prev = listOf("a.prev", "a[rel=prev]", ".link_prev"),
                next = listOf("a.next", "a[rel=next]", ".link_next")
            ),
            NovelSiteRule(
                name = "카카오페이지",
                hosts = listOf("page.kakao.com"),
                content = listOf("div#reader-area", "div#reader_area", "div.reader_contents", "div.txt_cont"),
                title = listOf("h1.title", ".title_area .title", "span.title"),
                series = listOf(".title_area a[href*='/content/']"),
                prev = listOf("a.prev", "button.prev", "a[rel=prev]"),
                next = listOf("a.next", "button.next", "a[rel=next]")
            ),
            NovelSiteRule(
                name = "노벨피아",
                hosts = listOf("novelpia.com"),
                content = listOf("#novel_text", "div.novel_text", "#novel_body", "div#novel_contents"),
                title = listOf("#novel_title", ".novel_title", "h1"),
                series = listOf("a[href*='/novel/']"),
                prev = listOf("a.prev", "a[rel=prev]", ".prev_btn"),
                next = listOf("a.next", "a[rel=next]", ".next_btn")
            ),
            NovelSiteRule(
                name = "조아라",
                hosts = listOf("joara.com"),
                content = listOf("#content_view", "div.novel_contents", "#contents", "div.contents"),
                title = listOf(".title", "h1", ".novel_title"),
                series = listOf(".title a"),
                prev = listOf("a.prev", "a[rel=prev]", ".btn_prev"),
                next = listOf("a.next", "a[rel=next]", ".btn_next")
            ),
            NovelSiteRule(
                name = "카카오웹툰",
                hosts = listOf("webtoon.kakao.com"),
                content = listOf("div#reader-area", "div#root .viewer", "div.viewer_contents"),
                title = listOf("h1", ".title"),
                prev = listOf("a.prev", "a[rel=prev]"),
                next = listOf("a.next", "a[rel=next]")
            ),
            NovelSiteRule(
                name = "리디",
                hosts = listOf("ridibooks.com"),
                content = listOf("div#book_viewer", "div.viewer", "div.reader"),
                title = listOf("h1", ".title"),
                prev = listOf("a.prev", "a[rel=prev]"),
                next = listOf("a.next", "a[rel=next]")
            ),
            NovelSiteRule(
                name = "네이버 카페·블로그 계열",
                hosts = listOf("blog.naver.com", "cafe.naver.com"),
                content = listOf("div#postViewArea", "div.se-main-container", "div#content-area", "div.post-view"),
                title = listOf("h3.se_textarea", "div.se-title-text", "h1"),
                prev = listOf("a.prev", "a[rel=prev]"),
                next = listOf("a.next", "a[rel=next]")
            )
        )

        /**
         * 웹소설 사이트는 느릴 때가 있어 넉넉히 잡되, 한 번의 호출이 영영 끝나지 않게 [callTimeout]으로 상한을 둔다.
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
                throw NovelExtractException(
                    "인터넷 주소를 입력해 주세요.",
                    ErrorClassifier.unsupportedSite(causeCode = "EMPTY_URL")
                )
            }
            val withScheme =
                if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
                else "https://$trimmed"
            val parsed = withScheme.toHttpUrlOrNull()
                ?: throw NovelExtractException(
                    "인터넷 주소를 확인해 주세요: $raw",
                    ErrorClassifier.unsupportedSite(url = trimmed, causeCode = "INVALID_URL")
                )
            return parsed.toString()
        }

        /** 상대 주소를 [base] 기준 절대 주소로 바꾼다. http(s)가 아니면 null. */
        fun absoluteUrl(base: String, ref: String): String? {
            val trimmed = ref.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
            if (trimmed.startsWith("javascript:", true)) return null
            val baseUrl = base.toHttpUrlOrNull() ?: return null
            return baseUrl.resolve(trimmed)?.toString()
        }

        /** 호스트에 맞는 사이트 규칙. 없으면 null(휴리스틱만 쓴다). */
        internal fun ruleFor(host: String): NovelSiteRule? {
            val lower = host.lowercase().removePrefix("www.")
            return SITE_RULES.firstOrNull { rule ->
                rule.hosts.any { it == lower || lower.endsWith(".$it") }
            }
        }

        /**
         * HTML 문자열만으로 [NovelChapter]를 만든다. 네트워크를 타지 않아 단위 테스트에서 그대로 쓴다.
         *
         * 본문을 찾지 못하면 [NovelExtractException]을 던진다. 자바스크립트로만 본문을 그리는 페이지는
         * "이 사이트는 자동 추출을 지원하지 않아요."로 알린다.
         */
        fun parsePage(html: String, finalUrl: String): NovelChapter {
            val doc = Jsoup.parse(html, finalUrl)
            val host = finalUrl.toHttpUrlOrNull()?.host.orEmpty()
            val rule = ruleFor(host)

            val content = pickContent(doc, rule)
            if (content == null) {
                if (looksScriptOnly(doc)) {
                    throw NovelExtractException(
                        SCRIPT_ONLY_MESSAGE,
                        ErrorClassifier.unsupportedSite(url = finalUrl, causeCode = "SCRIPT_ONLY")
                    )
                }
                throw NovelExtractException(
                    "이 페이지에서 소설 본문을 찾지 못했어요.",
                    ErrorClassifier.classifyHtml(html, finalUrl, fallbackCauseCode = "NO_CONTENT")
                )
            }

            val title = pickTitle(doc, rule, finalUrl)
            val paragraphs = stripTitleEcho(paragraphsOf(content), title)
            if (paragraphs.isEmpty()) {
                if (looksScriptOnly(doc)) {
                    throw NovelExtractException(
                        SCRIPT_ONLY_MESSAGE,
                        ErrorClassifier.unsupportedSite(url = finalUrl, causeCode = "SCRIPT_ONLY")
                    )
                }
                throw NovelExtractException(
                    "이 페이지에서 소설 본문을 찾지 못했어요.",
                    ErrorClassifier.classifyHtml(html, finalUrl, fallbackCauseCode = "NO_CONTENT")
                )
            }

            return NovelChapter(
                title = title,
                url = finalUrl,
                prevUrl = pickNav(doc, finalUrl, rule?.prev, PREV_LABELS, "prev"),
                nextUrl = pickNav(doc, finalUrl, rule?.next, NEXT_LABELS, "next"),
                seriesTitle = pickSeriesTitle(doc, rule, finalUrl),
                paragraphs = paragraphs
            )
        }

        /** 자바스크립트로만 본문을 그리는 페이지에 쓰는 안내 문장. */
        const val SCRIPT_ONLY_MESSAGE = "이 사이트는 자동 추출을 지원하지 않아요."

        /** 브라우저가 그린 DOM에서도 본문을 충분히 찾지 못했을 때의 안내 문장. */
        const val RENDERED_TOO_SHORT_MESSAGE = "이 화면에서 본문을 충분히 읽지 못했어요."

        /** 사이트 전용 소스가 있는 호스트를 브라우저 DOM으로 열려고 할 때의 안내 문장. */
        const val SITE_HAS_OWN_SOURCE_MESSAGE = "이 사이트는 앱의 전용 소스로 열어요."

        // ------------------------------------------------------------ 본문 고르기

        /** 사이트 규칙 → 휴리스틱 순서로 본문 컨테이너를 고른다. */
        private fun pickContent(doc: Document, rule: NovelSiteRule?): Element? {
            if (rule != null) {
                for (selector in rule.content) {
                    val found = runCatching { doc.select(selector) }.getOrNull().orEmpty()
                    for (element in found) {
                        if (textLength(element) < MIN_RULE_CHARS) continue
                        if (linkRatio(element) > 0.6) continue
                        // 규칙이 큰 틀을 가리키면 안쪽의 본문 요소로 내려간다.
                        return refineContent(element)
                    }
                }
            }
            return heuristicContent(doc)
        }

        /**
         * [element] 안에서 가장 그럴듯한 본문 요소를 고른다.
         *
         * 규칙이 `#contents`처럼 페이지 전체를 감싸는 틀을 가리키는 경우가 있어,
         * 자식 중 점수가 [element]의 80% 이상인 것이 있으면 그쪽으로 내려간다(더 깊은 쪽 우선).
         */
        private fun refineContent(element: Element): Element {
            var best = element
            var bestScore = scoreOf(element)
            var depth = 0
            while (depth++ < 8) {
                var next: Element? = null
                var nextScore = 0.0
                for (child in best.children()) {
                    val score = scoreOf(child)
                    if (score > nextScore) {
                        next = child
                        nextScore = score
                    }
                }
                val threshold = maxOf(bestScore * 0.8, MIN_RULE_CHARS.toDouble())
                if (next == null || nextScore < threshold || nextScore <= bestScore) break
                best = next
                bestScore = nextScore
            }
            return best
        }

        /**
         * 페이지 안의 컨테이너들을 점수로 비교해 본문을 고른다.
         *
         * 점수는 `글자 수 × (1 - 링크 글자 비율) + 줄 수 × 30 + 문단 수 × 45`이고,
         * 광고·메뉴·댓글 같은 표시가 붙은 요소는 후보에서 뺀다.
         * 같은 점수대면 더 깊은(안쪽) 요소를 고른다.
         */
        private fun heuristicContent(doc: Document): Element? {
            var best: Element? = null
            var bestScore = 0.0
            var bestDepth = -1

            // 글자 수를 한 번에(자식부터) 더해 두고, 후보를 먼저 줄인다. 큰 페이지에서 text()를
            // 요소마다 다시 부르면 느려지기 때문이다.
            val lengths = HashMap<Element, Int>()
            val all = doc.getAllElements()
            for (index in all.size - 1 downTo 0) {
                val element = all[index]
                var total = element.ownText().trim().length
                var hasChildText = false
                for (child in element.children()) {
                    val length = lengths[child] ?: 0
                    if (length > 0) hasChildText = true
                    total += length
                }
                if (hasChildText && total > 0) total += 1
                lengths[element] = total
            }

            for (element in all) {
                val tag = element.tagName().lowercase()
                if (tag !in CANDIDATE_TAGS) continue
                if (isJunkElement(element)) continue
                if ((lengths[element] ?: 0) < MIN_BODY_CHARS) continue
                val score = scoreOf(element)
                if (score <= 0.0) continue
                val depth = element.parents().size
                if (score > bestScore || (score >= bestScore * 0.95 && depth > bestDepth)) {
                    best = element
                    bestScore = score
                    bestDepth = depth
                }
            }
            return best?.let { refineContent(it) }
        }

        /** 본문 후보 점수. 쓸 수 없는 요소는 0.0. */
        private fun scoreOf(element: Element): Double {
            if (isJunkElement(element)) return 0.0
            val text = element.text()
            val length = text.trim().length
            if (length < MIN_BODY_CHARS) return 0.0
            val ratio = linkRatio(element)
            if (ratio > 0.6) return 0.0
            val lineCount = element.wholeText().split('\n').count { it.isNotBlank() }
            val paragraphCount = element.select("p").size
            if (lineCount < 3 && paragraphCount < 3) return 0.0
            return length * (1.0 - ratio) + lineCount * 30.0 + paragraphCount * 45.0
        }

        private fun textLength(element: Element): Int = element.text().trim().length

        /** 요소 안 글자 중 링크 글자가 차지하는 비율(0~1). */
        private fun linkRatio(element: Element): Double {
            val total = element.text().trim().length
            if (total <= 0) return 1.0
            val linked = element.select("a").sumOf { it.text().trim().length }
            return (linked.toDouble() / total).coerceIn(0.0, 1.0)
        }

        // ------------------------------------------------------------ 문단 정규화

        /**
         * [root] 안의 글자를 문단 목록으로 만든다.
         *
         * `<br>`과 블록 태그(`<p>`, `<div>` 등)에서 문단을 끊고, 광고·저작권 문구와
         * "구독"·"댓글" 같은 화면 글자, 페이지 번호만 있는 줄은 버린다.
         */
        internal fun paragraphsOf(root: Element): List<String> {
            val raw = ArrayList<String>()
            val buffer = StringBuilder()

            fun flush() {
                val text = buffer.toString()
                buffer.setLength(0)
                if (text.isEmpty()) return
                for (line in text.split('\n')) {
                    val normalized = normalizeLine(line)
                    if (normalized.isNotEmpty()) raw.add(normalized)
                }
            }

            fun walk(node: Node) {
                when (node) {
                    is TextNode -> buffer.append(node.text())
                    is Element -> {
                        val tag = node.tagName().lowercase()
                        if (tag in SKIP_TAGS) return
                        if (tag == "br") {
                            flush()
                            return
                        }
                        if (isJunkElement(node)) return
                        val block = tag in BLOCK_TAGS
                        if (block) flush()
                        for (child in node.childNodes()) walk(child)
                        if (block) flush()
                    }
                    else -> node.childNodes().forEach { walk(it) }
                }
            }

            walk(root)
            flush()

            val result = ArrayList<String>(minOf(raw.size, MAX_PARAGRAPHS))
            for (line in raw) {
                if (isNoiseLine(line)) continue
                if (result.size >= MAX_PARAGRAPHS) break
                result.add(line)
            }
            return result
        }

        /** 본문 첫 줄이 화면 제목과 같으면 뺀다(본문 위에 제목을 한 번 더 넣는 사이트). */
        internal fun stripTitleEcho(paragraphs: List<String>, title: String): List<String> {
            if (paragraphs.size <= 1) return paragraphs
            val normalizedTitle = normalizeLine(title).lowercase()
            if (normalizedTitle.isEmpty()) return paragraphs
            val first = normalizeLine(paragraphs.first()).lowercase()
            if (first == normalizedTitle || first == normalizedTitle.trim('"', '\'', '“', '”', '[', ']')) {
                return paragraphs.drop(1)
            }
            return paragraphs
        }

        /** 한 줄의 공백을 정리한다(탭·겹친 공백·특수 공백을 보통 공백 하나로, 앞뒤 공백 제거). */
        internal fun normalizeLine(line: String): String {
            if (line.isEmpty()) return ""
            val builder = StringBuilder(line.length)
            var lastWasSpace = true // 앞쪽 공백은 버린다.
            for (c in line) {
                val ch = when (c) {
                    '\u00A0', '\u3000', '\u2007', '\u202F', '\t', '\u000B', '\u000C' -> ' '
                    '\u200B', '\u200C', '\u200D', '\uFEFF' -> continue
                    else -> c
                }
                if (ch == ' ' || ch == '\r') {
                    if (!lastWasSpace) {
                        builder.append(' ')
                        lastWasSpace = true
                    }
                } else {
                    builder.append(ch)
                    lastWasSpace = false
                }
            }
            return builder.toString().trim()
        }

        /** 본문이 아니라 화면 글자인 줄. */
        internal fun isNoiseLine(line: String): Boolean {
            val text = line.trim()
            if (text.isEmpty()) return true
            if (PAGE_NUMBER.matches(text)) return true
            val lower = text.lowercase().trimEnd('.', '!', '?', ' ', '·', ':')
            if (text.length <= 20 && lower in UI_LABELS) return true
            if (text.length <= 20 && COMMENT_COUNT.matches(text)) return true
            // 광고·저작권 안내는 짧은 줄에서만 본다(긴 본문 문단에 그 말이 섞여 있어도 살린다).
            return text.length <= 120 && AD_LINE.matches(text)
        }

        // ------------------------------------------------------------ 제목·작품명·이전/다음 화

        /** 화면 제목. 사이트의 화 제목 메타 → 사이트 규칙 → 보통 메타 → `<h1>` → 문서 제목 순서로 본다. */
        private fun pickTitle(doc: Document, rule: NovelSiteRule?, finalUrl: String): String {
            for (name in CHAPTER_TITLE_META) {
                val content = metaContent(doc, name)
                if (!content.isNullOrBlank()) {
                    val cleaned = content.replace(WHITESPACE, " ").trim()
                    if (cleaned.isNotEmpty()) return cleaned.take(120)
                }
            }
            if (rule != null) {
                for (selector in rule.title) {
                    val text = runCatching { doc.select(selector).firstOrNull()?.text() }.getOrNull()
                    val cleaned = text?.replace(WHITESPACE, " ")?.trim().orEmpty()
                    if (cleaned.length in 2..120) return cleaned
                }
            }
            for (name in TITLE_META) {
                val content = metaContent(doc, name)
                if (!content.isNullOrBlank()) {
                    val cleaned = documentTitle(content)
                    if (cleaned.isNotEmpty()) return cleaned.take(120)
                }
            }
            val heading = doc.select("h1").firstOrNull { it.text().trim().length in 2..120 }
            if (heading != null) return heading.text().replace(WHITESPACE, " ").trim().take(120)

            val fromDocument = documentTitle(doc.title())
            return fromDocument.ifEmpty { finalUrl }.take(120)
        }

        /** 문서 제목에서 사이트 이름 꼬리를 뗀다(`12화 - 문피아` → `12화`). */
        private fun documentTitle(raw: String): String {
            val cleaned = raw.replace(WHITESPACE, " ").trim()
            if (cleaned.isEmpty()) return ""
            val firstSeparator = TITLE_TAIL.find(cleaned) ?: return cleaned
            val head = cleaned.substring(0, firstSeparator.range.first).trim()
            return if (head.length >= 2) head else cleaned
        }

        /** 작품명. 메타 태그 → 사이트 규칙 → 작품 목록 링크 글자 순서로 본다. 없으면 null. */
        private fun pickSeriesTitle(doc: Document, rule: NovelSiteRule?, finalUrl: String): String? {
            for (name in SERIES_META) {
                val content = metaContent(doc, name)
                if (!content.isNullOrBlank()) return content.replace(WHITESPACE, " ").trim().take(80)
            }
            if (rule != null) {
                for (selector in rule.series) {
                    val text = runCatching { doc.select(selector).firstOrNull()?.text() }.getOrNull()
                    val cleaned = text?.replace(WHITESPACE, " ")?.trim().orEmpty()
                    if (cleaned.length in 2..60 && cleaned.lowercase() !in GENERIC_LINK_LABELS) {
                        return cleaned
                    }
                }
            }
            for (a in doc.select("a[href]")) {
                val href = a.attr("href")
                val abs = absoluteUrl(finalUrl, href) ?: continue
                if (!looksLikeSeriesList(abs)) continue
                val text = a.text().replace(WHITESPACE, " ").trim()
                if (text.length in 2..60 && text.lowercase() !in GENERIC_LINK_LABELS) return text
            }
            return null
        }

        /** 작품 목록·시리즈 주소처럼 생겼는지(`/novel/123`, `/series/abc`). */
        private fun looksLikeSeriesList(url: String): Boolean {
            val parsed = url.toHttpUrlOrNull() ?: return false
            val segments = parsed.pathSegments.filter { it.isNotEmpty() }
            if (segments.isEmpty()) return false
            val head = segments.first().substringBefore('.').lowercase()
            return head in SERIES_LIST_SEGMENTS
        }

        /** 메타 태그(property 또는 name)의 content. 없으면 null. */
        private fun metaContent(doc: Document, name: String): String? = doc.select("meta").firstOrNull {
            it.attr("property").equals(name, true) || it.attr("name").equals(name, true)
        }?.attr("content")?.takeIf { it.isNotBlank() }

        /**
         * 이전 화 / 다음 화 주소. 사이트 규칙 → `rel` → 링크 글자·class 순서로 찾는다.
         * 자기 자신을 가리키는 링크는 쓰지 않는다(첫 화의 "이전" 같은 경우).
         */
        private fun pickNav(
            doc: Document,
            finalUrl: String,
            selectors: List<String>?,
            labels: Set<String>,
            rel: String
        ): String? {
            if (selectors != null) {
                for (selector in selectors) {
                    val href = runCatching { doc.select(selector).firstOrNull()?.attr("href") }.getOrNull()
                    val abs = absoluteUrl(finalUrl, href.orEmpty()) ?: continue
                    if (abs != finalUrl) return abs
                }
            }
            for (element in doc.select("a[href], link[href]")) {
                val rels = element.attr("rel").lowercase().split(Regex("""\s+"""))
                if (rels.contains(rel)) {
                    val abs = absoluteUrl(finalUrl, element.attr("href")) ?: continue
                    if (abs != finalUrl) return abs
                }
            }
            val classPattern = if (rel == "prev") PREV_CLASS else NEXT_CLASS
            for (a in doc.select("a[href]")) {
                val abs = absoluteUrl(finalUrl, a.attr("href")) ?: continue
                if (abs == finalUrl) continue
                val label = a.text().replace(WHITESPACE, " ").trim().lowercase()
                val marker = "${a.className()} ${a.id()}".lowercase()
                if (label in labels || classPattern.containsMatchIn(marker)) return abs
            }
            return null
        }

        /** 자바스크립트로만 본문을 그리는 페이지인지. */
        private fun looksScriptOnly(doc: Document): Boolean {
            val bodyText = doc.body()?.text()?.trim().orEmpty()
            if (bodyText.length >= MIN_BODY_CHARS) return false
            if (doc.select("div#root, div#app, div#__next, div#__nuxt").isNotEmpty()) return true
            val scriptSize = doc.select("script").sumOf { it.data().length }
            return scriptSize > maxOf(bodyText.length * 2, 200)
        }

        private fun isJunkElement(element: Element): Boolean {
            val tag = element.tagName().lowercase()
            if (tag in SKIP_TAGS || tag in JUNK_TAGS) return true
            if (tag == "body" || tag == "html") return false
            val marker = element.id() + " " + element.className()
            return marker.isNotBlank() && JUNK_MARKER.containsMatchIn(marker)
        }

        private fun decode(bytes: ByteArray, mediaType: MediaType?): String {
            var charset: Charset? = mediaType?.charset()
            if (charset == null) {
                val head = String(bytes, 0, minOf(bytes.size, 2048), Charsets.ISO_8859_1)
                val name = META_CHARSET.find(head)?.groupValues?.get(1)
                if (!name.isNullOrBlank()) charset = runCatching { Charset.forName(name) }.getOrNull()
            }
            return String(bytes, charset ?: Charsets.UTF_8)
        }

        private val PREV_CLASS = Regex("""(^|[^a-z])prev([^a-z]|$)""", RegexOption.IGNORE_CASE)
        private val NEXT_CLASS = Regex("""(^|[^a-z])next([^a-z]|$)""", RegexOption.IGNORE_CASE)
    }
}

/**
 * 웹소설 사이트 하나의 추출 규칙. [hosts]는 호스트의 끝부분과 비교한다(`munpia.com`은 `www.munpia.com`도 포함).
 *
 * 선택자는 위에서부터 차례로 시도하고, 본문 선택자가 모두 실패하면 휴리스틱으로 넘어간다.
 */
internal data class NovelSiteRule(
    val name: String,
    val hosts: List<String>,
    val content: List<String>,
    val title: List<String> = emptyList(),
    val series: List<String> = emptyList(),
    val prev: List<String> = emptyList(),
    val next: List<String> = emptyList()
)
