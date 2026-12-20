package com.kkabi.comicviewer.core.error

import com.kkabi.comicviewer.core.ComicChapter
import com.kkabi.comicviewer.core.ComicExtractException
import com.kkabi.comicviewer.core.ComicExtractor
import com.kkabi.comicviewer.core.ComicImage
import com.kkabi.comicviewer.core.ChapterDownloadStore
import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.MarumaruNovelSource
import com.kkabi.comicviewer.core.NovelExtractException
import com.kkabi.comicviewer.core.NovelExtractor
import com.kkabi.comicviewer.core.SiteHttp
import com.kkabi.comicviewer.core.SiteHttpRequest
import com.kkabi.comicviewer.core.SiteHttpResponse
import com.kkabi.comicviewer.core.download.DownloadFailureReason
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.concurrent.TimeUnit

/**
 * P0-2 통합 검증 — [ComicExtractor]·[NovelExtractor]·[MarumaruNovelSource]·[ChapterDownloadStore]가
 * 기존 예외 메시지·동작을 유지하면서 [ViewerError] 분류를 함께 싣는지 확인한다.
 */
class CoreErrorIntegrationTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer

    /** 테스트가 빨리 끝나도록 대기 시간을 1ms로 줄인 viewer 정책. */
    private val fastPolicy = RetryPolicy(
        maxAttempts = 3,
        stepsMillis = listOf(1L, 1L),
        jitterRatio = 0.0
    )

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun client(readTimeoutMs: Long = 5_000): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(readTimeoutMs, TimeUnit.MILLISECONDS)
        .callTimeout(readTimeoutMs + 5_000, TimeUnit.MILLISECONDS)
        .build()

    private fun comicExtractor(): ComicExtractor = ComicExtractor(
        client = client(),
        retryPolicy = fastPolicy
    )

    private fun novelExtractor(): NovelExtractor = NovelExtractor(
        client = client(),
        retryPolicy = fastPolicy
    )

    // ---------------------------------------------------------------- ComicExtractor

    @Test
    fun `ComicExtractor 503 반복은 SERVER_ERROR로 분류되고 3번 시도한다`() {
        server.pageFailures.set(10)

        val error = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/1")
        }

        assertTrue(error.message.orEmpty().contains("503"))
        val viewer = error.viewerError
        assertEquals(ViewerErrorCategory.SERVER_ERROR, viewer.category)
        assertTrue(viewer.retryable)
        assertEquals(503, viewer.httpStatus)
        assertEquals("HTTP_503", viewer.causeCode)
        assertEquals(ViewerErrorScope.SITE_CONNECTION, viewer.scope)
        assertEquals("127.0.0.1", viewer.host)
        assertEquals(1L, viewer.suggestedWaitMs)
        assertEquals(3, server.requestsTo("/comic/1").size)
    }

    @Test
    fun `ComicExtractor 404는 한 번에 NOT_FOUND로 실패한다`() {
        val error = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/missing")
        }

        assertTrue(error.message.orEmpty().contains("404"))
        assertEquals(ViewerErrorCategory.NOT_FOUND, error.viewerError.category)
        assertFalse(error.viewerError.retryable)
        assertEquals(404, error.viewerError.httpStatus)
        assertEquals(1, server.requestsTo("/missing").size)
    }

    @Test
    fun `ComicExtractor 429는 Retry-After를 읽어 재시도하고 분류한다`() {
        server.pageStatus = 429
        server.pageRetryAfterSeconds = 0
        server.pageHtml = "too many requests"

        val error = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/1")
        }

        assertTrue(error.message.orEmpty().contains("429"))
        val viewer = error.viewerError
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, viewer.category)
        assertTrue(viewer.retryable)
        assertEquals(429, viewer.httpStatus)
        assertEquals("HTTP_429", viewer.causeCode)
        assertEquals(0L, viewer.suggestedWaitMs)
        assertEquals(3, server.requestsTo("/comic/1").size)
    }

    @Test
    fun `ComicExtractor 403은 재시도하지 않고 캡차와 차단을 나눈다`() {
        server.pageStatus = 403
        server.pageHtml = "<html><body>접근이 차단되었습니다.</body></html>"

        val blocked = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/1")
        }
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, blocked.viewerError.category)
        assertEquals("HTTP_403", blocked.viewerError.causeCode)
        assertFalse(blocked.viewerError.retryable)
        assertTrue(blocked.viewerError.suggestsBrowser)
        assertEquals(1, server.requestsTo("/comic/1").size)

        server.pageHtml = "<html><body><form class=\"captcha\">captcha</form></body></html>"
        val captcha = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/2")
        }
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, captcha.viewerError.category)
        assertEquals("CAPTCHA", captcha.viewerError.causeCode)
        assertEquals(1, server.requestsTo("/comic/2").size)
    }

    @Test
    fun `ComicExtractor 200 페이지에 이미지가 없으면 캡차와 빈 결과를 나눈다`() {
        server.pageHtml = "<html><head><title>확인</title></head><body>Please complete the captcha</body></html>"
        val captcha = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/captcha")
        }
        assertTrue(captcha.message.orEmpty().contains("이미지"))
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, captcha.viewerError.category)
        assertEquals("CAPTCHA", captcha.viewerError.causeCode)
        assertEquals(1, server.requestsTo("/comic/captcha").size)

        server.pageHtml = "<html><head><title>빈 페이지</title></head><body><p>내용만 있고 그림은 없어요.</p></body></html>"
        val empty = assertThrows(ComicExtractException::class.java) {
            comicExtractor().extract("${server.baseUrl}/comic/empty")
        }
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, empty.viewerError.category)
        assertEquals("NO_IMAGES", empty.viewerError.causeCode)
        assertFalse(empty.viewerError.retryable)
        assertEquals(1, server.requestsTo("/comic/empty").size)
    }

    @Test
    fun `ComicExtractor 잘못된 주소는 UNSUPPORTED_SITE로 분류한다`() {
        val blank = assertThrows(ComicExtractException::class.java) { comicExtractor().extract("   ") }
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, blank.viewerError.category)
        assertEquals("EMPTY_URL", blank.viewerError.causeCode)
        assertFalse(blank.viewerError.retryable)

        val invalid = assertThrows(ComicExtractException::class.java) { comicExtractor().extract("not a url") }
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, invalid.viewerError.category)
        assertEquals("INVALID_URL", invalid.viewerError.causeCode)
    }

    // ---------------------------------------------------------------- NovelExtractor

    @Test
    fun `NovelExtractor 503은 SERVER_ERROR로 분류되고 3번 시도한다`() {
        server.pageFailures.set(10)

        val error = assertThrows(NovelExtractException::class.java) {
            novelExtractor().extract("${server.baseUrl}/novel/1")
        }

        assertTrue(error.message.orEmpty().contains("503"))
        assertEquals(ViewerErrorCategory.SERVER_ERROR, error.viewerError.category)
        assertTrue(error.viewerError.retryable)
        assertEquals(503, error.viewerError.httpStatus)
        assertEquals(3, server.requestsTo("/novel/1").size)
    }

    @Test
    fun `NovelExtractor 404는 NOT_FOUND로 분류한다`() {
        val error = assertThrows(NovelExtractException::class.java) {
            novelExtractor().extract("${server.baseUrl}/missing")
        }

        assertEquals(ViewerErrorCategory.NOT_FOUND, error.viewerError.category)
        assertFalse(error.viewerError.retryable)
        assertEquals(1, server.requestsTo("/missing").size)
    }

    @Test
    fun `NovelExtractor 로그인 페이지는 AUTH_OR_CAPTCHA이고 메시지는 그대로다`() {
        server.pageHtml = "<html><head><title>회차 목록</title></head><body><p>로그인이 필요합니다.</p></body></html>"

        val error = assertThrows(NovelExtractException::class.java) {
            novelExtractor().extract("${server.baseUrl}/novel")
        }

        assertTrue("기존 사용자 문장 유지: ${error.message}", error.message.orEmpty().contains("본문"))
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, error.viewerError.category)
        assertEquals("LOGIN_REQUIRED", error.viewerError.causeCode)
        assertFalse(error.viewerError.retryable)
        assertEquals(1, server.requestsTo("/novel").size)
    }

    @Test
    fun `NovelExtractor 스크립트 전용 페이지는 UNSUPPORTED_SITE로 분류한다`() {
        server.pageHtml = """
            <html><head><title>로딩 중</title><script src="/app.js"></script></head>
            <body><div id="root"></div><script>window.__NEXT_DATA__ = {"props":{}};</script></body></html>
        """.trimIndent()

        val error = assertThrows(NovelExtractException::class.java) {
            novelExtractor().extract("${server.baseUrl}/novel/spa")
        }

        assertEquals(NovelExtractor.SCRIPT_ONLY_MESSAGE, error.message)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, error.viewerError.category)
        assertEquals("SCRIPT_ONLY", error.viewerError.causeCode)
        assertFalse(error.viewerError.retryable)
        assertEquals(1, server.requestsTo("/novel/spa").size)
    }

    // ---------------------------------------------------------------- MarumaruNovelSource

    @Test
    fun `MarumaruNovelSource 401은 AUTH_OR_CAPTCHA로 분류한다`() {
        val site = FakeMarumaru(readerStatus = 401)

        val error = assertThrows(NovelExtractException::class.java) {
            MarumaruNovelSource(http = site, retryDelayMillis = 0L).load("https://marumaru118.com/novel/48744/1001")
        }

        assertTrue(error.message.orEmpty().contains("401"))
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, error.viewerError.category)
        assertFalse(error.viewerError.retryable)
        assertEquals(401, error.viewerError.httpStatus)
        assertEquals(1, site.readerRequests.size)
    }

    @Test
    fun `MarumaruNovelSource 503 반복은 SERVER_ERROR이고 3번 시도한다`() {
        val site = FakeMarumaru(readerStatus = 503)

        val error = assertThrows(NovelExtractException::class.java) {
            MarumaruNovelSource(http = site, retryDelayMillis = 0L).load("https://marumaru118.com/novel/48744/1001")
        }

        assertTrue(error.message.orEmpty().contains("503"))
        assertEquals(ViewerErrorCategory.SERVER_ERROR, error.viewerError.category)
        assertTrue(error.viewerError.retryable)
        assertEquals(503, error.viewerError.httpStatus)
        assertEquals(3, site.readerRequests.size)
    }

    @Test
    fun `MarumaruNovelSource 429는 Retry-After를 쓰고 3번 뒤 분류된 오류를 낸다`() {
        val site = FakeMarumaru(listStatus = 429, listHeaders = mapOf("Retry-After" to "0"))

        val error = assertThrows(NovelExtractException::class.java) {
            MarumaruNovelSource(http = site, retryDelayMillis = 0L).load("https://marumaru118.com/novel/48744/1001")
        }

        assertTrue(error.message.orEmpty().contains("429"))
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, error.viewerError.category)
        assertTrue(error.viewerError.retryable)
        assertEquals(429, error.viewerError.httpStatus)
        assertEquals(0L, error.viewerError.suggestedWaitMs)
        assertEquals(3, site.listRequests.size)
    }

    @Test
    fun `MarumaruNovelSource 잘못된 호스트와 빈 본문을 분류한다`() {
        val site = FakeMarumaru()

        val host = assertThrows(NovelExtractException::class.java) {
            MarumaruNovelSource(http = site, retryDelayMillis = 0L).load("https://example.com/novel/48744/1001")
        }
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, host.viewerError.category)
        assertEquals("UNSUPPORTED_HOST", host.viewerError.causeCode)
        assertTrue("요청을 보내지 않는다", site.requests.isEmpty())

        val emptySite = FakeMarumaru(textBody = "")
        val empty = assertThrows(NovelExtractException::class.java) {
            MarumaruNovelSource(http = emptySite, retryDelayMillis = 0L).load("https://marumaru118.com/novel/48744/1001")
        }
        assertEquals(MarumaruNovelSource.EMPTY_BODY_MESSAGE, empty.message)
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, empty.viewerError.category)
        assertEquals("EMPTY_BODY", empty.viewerError.causeCode)
    }

    // ---------------------------------------------------------------- ChapterDownloadStore

    @Test
    fun `ChapterDownloadStore 이미지 403 실패 이슈에 이미지 범위 분류가 붙는다`() {
        server.imageStatus = 403
        val store = ChapterDownloadStore(temp.newFolder("store"), client())
        val chapter = ComicChapter(
            title = "1화",
            url = "${server.baseUrl}/comic/1",
            images = listOf(ComicImage("${server.baseUrl}/img/1.jpg", "${server.baseUrl}/comic/1"))
        )

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패여야 해요: $state", state is DownloadState.Failed)
        val issue = store.issues.value[chapter.url]
        assertNotNull(issue)
        assertEquals(DownloadFailureReason.FORBIDDEN, issue!!.reason)
        val viewer = issue.viewerError
        assertNotNull("P0-2 분류가 붙어야 해요", viewer)
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, viewer!!.category)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, viewer.scope)
        assertEquals(403, viewer.httpStatus)
        assertFalse(viewer.retryable)
        assertTrue(viewer.suggestsBrowser)
    }

    @Test
    fun `ChapterDownloadStore 캡차 이미지 이슈는 AUTH_OR_CAPTCHA 범위 분류가 붙는다`() {
        server.imageHtmlStatus = 403
        server.imageHtml = "<html><body><form class=\"captcha\">captcha</form></body></html>"
        val store = ChapterDownloadStore(temp.newFolder("store2"), client())
        val chapter = ComicChapter(
            title = "1화",
            url = "${server.baseUrl}/comic/2",
            images = listOf(ComicImage("${server.baseUrl}/img/2.jpg", "${server.baseUrl}/comic/2"))
        )

        store.downloadChapter(chapter)
        val state = awaitFinished(store, chapter.url)

        assertTrue("실패여야 해요: $state", state is DownloadState.Failed)
        val issue = store.issues.value[chapter.url]!!
        assertTrue(issue.needsBrowser)
        val viewer = issue.viewerError!!
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, viewer.category)
        assertEquals("CAPTCHA", viewer.causeCode)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, viewer.scope)
        assertFalse(viewer.retryable)
    }

    private fun awaitFinished(store: ChapterDownloadStore, url: String, timeoutMs: Long = 20_000): DownloadState {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val state = store.states.value[url]
            if (state is DownloadState.Completed || state is DownloadState.Failed) return state
            Thread.sleep(20)
        }
        throw AssertionError("시간 안에 끝나지 않았어요: ${store.states.value[url]}")
    }

    /** 마루마루 API와 본문 파일을 흉내 내는 가짜 [SiteHttp]. */
    private class FakeMarumaru(
        var listStatus: Int = 200,
        var listHeaders: Map<String, String> = emptyMap(),
        var readerStatus: Int = 200,
        var textBody: String = "충분히 긴 본문입니다. 오래된 저택의 문이 천천히 열렸다. ".repeat(5)
    ) : SiteHttp {

        val requests = ArrayList<SiteHttpRequest>()
        val listRequests: List<SiteHttpRequest> get() = requests.filter { it.url.contains("/episodes?") }
        val readerRequests: List<SiteHttpRequest> get() = requests.filter { it.url.contains("/reader/A2/episodes/") }

        override fun get(request: SiteHttpRequest): SiteHttpResponse {
            requests.add(request)
            val url = request.url
            return when {
                url.contains("/episodes?") -> if (listStatus != 200) SiteHttpResponse(listStatus, "busy", listHeaders)
                else SiteHttpResponse(
                    200,
                    """{"items":[{"id":1001,"number":1,"title":"1화"}],"total":1,"page":0,"size":1}"""
                )

                Regex("""/api/works/\d+$""").containsMatchIn(url) ->
                    SiteHttpResponse(200, """{"work":{"id":48744,"title":"시험작 소설"}}""")

                url.contains("/reader/A2/episodes/") -> if (readerStatus != 200) SiteHttpResponse(readerStatus, "")
                else SiteHttpResponse(
                    200,
                    """{"ok":true,"item":{"id":1001,"number":1,"title":"1화 제목","embed_url":"https://peer.test/novel/48744/1001.dat"}}"""
                )

                url.startsWith("https://peer.test/") -> SiteHttpResponse(200, textBody)
                else -> SiteHttpResponse(404, "")
            }
        }
    }
}
