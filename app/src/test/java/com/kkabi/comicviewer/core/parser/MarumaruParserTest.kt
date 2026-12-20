package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.download.BrowserChallenge
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 마루마루 SPA 파서 — 정적 HTML → API/JSON → WebView DOM 폴백 계약 검증. */
class MarumaruParserTest {

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private class FakeDom(
        private val result: DynamicCollectResult
    ) : DynamicDomCollector {
        val requests = ArrayList<DynamicCollectRequest>()
        override suspend fun collect(request: DynamicCollectRequest): DynamicCollectResult {
            requests.add(request)
            return result
        }
    }

    private fun registry(dom: DynamicDomCollector? = null, waits: MutableList<Long>? = null): SiteParserRegistry =
        ParserTestSupport.registry(
            server,
            fetcher = ParserTestSupport.fetcher(waits = waits),
            dom = dom
        )

    // ---------------------------------------------------------------- 정적 HTML·임베드 JSON

    @Test
    fun `정적 HTML에 심긴 JSON 이미지 목록을 먼저 읽는다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/20"] = """
            <html><head><title>테스트 웹툰 5화</title></head><body>
            <img src="/static/logo.png">
            <script>
              window.__DATA__ = {"images":["https://img.example.com/webtoon/10/20/abc123.webp","https:\/\/img.example.com\/webtoon\/10\/20\/def456.webp"]};
            </script>
            </body></html>
        """.trimIndent()

        val outcome = registry().extractImageUrls("${server.baseUrl}/webtoon/10/20")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        val value = success.value
        assertEquals(
            listOf(
                "https://img.example.com/webtoon/10/20/abc123.webp",
                "https://img.example.com/webtoon/10/20/def456.webp"
            ),
            value.images.map { it.url }
        )
        assertEquals("10", value.workId)
        assertEquals("20", value.episodeId)
        assertEquals("테스트 웹툰 5화", value.title)
        assertEquals("${server.baseUrl}/webtoon/10", value.seriesKey)
        assertEquals(2, value.expectedCount)
        assertEquals(CountSource.PAGE_DISPLAYED, value.expectedCountSource)
        assertEquals(listOf("img.example.com"), value.cdnHosts)
    }

    @Test
    fun `정적 HTML의 img 지연 속성에서도 webtoon 이미지 주소를 읽는다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/21"] = """
            <html><body>
            <img src="/webtoon/10/21/p1.webp">
            <img src="/static/loading.gif" data-src="https://img.example.com/webtoon/10/21/p2.webp">
            <img src="/webtoon/10/21/p1.webp">
            </body></html>
        """.trimIndent()

        val outcome = registry().extractImageUrls("${server.baseUrl}/webtoon/10/21") as ParseOutcome.Success

        assertEquals(
            listOf(
                "${server.baseUrl}/webtoon/10/21/p1.webp",
                "https://img.example.com/webtoon/10/21/p2.webp"
            ),
            outcome.value.images.map { it.url }
        )
        assertEquals(1, server.requestsTo("/webtoon/10/21").size)
    }

    // ---------------------------------------------------------------- API/JSON 2순위

    @Test
    fun `페이지 스크립트가 부르는 API 경로가 보이면 그 JSON 응답에서 이미지 목록을 읽는다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/22"] = """
            <html><head><title>API 웹툰</title></head><body>
            <div id="app"></div>
            <script>
              fetch("/api/webtoon/episode/22").then(r => r.json()).then(render);
            </script>
            </body></html>
        """.trimIndent()
        server.pageHtmlByPath["/api/webtoon/episode/22"] =
            """{"data":{"images":["https://img.example.com/webtoon/10/22/x1.webp","https://img.example.com/webtoon/10/22/x2.webp"]}}"""

        val outcome = registry().extractImageUrls("${server.baseUrl}/webtoon/10/22")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.API_JSON, success!!.stage)
        assertEquals(
            listOf(
                "https://img.example.com/webtoon/10/22/x1.webp",
                "https://img.example.com/webtoon/10/22/x2.webp"
            ),
            success.value.images.map { it.url }
        )
        assertEquals("API 웹툰", success.value.title)
        assertEquals(CountSource.API_COUNT, success.value.expectedCountSource)
        assertEquals(1, server.requestsTo("/api/webtoon/episode/22").size)
    }

    @Test
    fun `API JSON이 상대 파일 이름과 imageBase를 주면 webtoon 경로로 조립한다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/23"] = """
            <html><head><title>상대 이름</title></head><body>
            <script>fetch("/api/webtoon/23")</script>
            </body></html>
        """.trimIndent()
        server.pageHtmlByPath["/api/webtoon/23"] =
            """{"imageBase":"https://cdn.example.com","images":["a.webp","b.webp"]}"""

        val outcome = registry().extractImageUrls("${server.baseUrl}/webtoon/10/23") as ParseOutcome.Success

        assertEquals(ExtractionStage.API_JSON, outcome.stage)
        assertEquals(
            listOf(
                "https://cdn.example.com/webtoon/10/23/a.webp",
                "https://cdn.example.com/webtoon/10/23/b.webp"
            ),
            outcome.value.images.map { it.url }
        )
    }

    // ---------------------------------------------------------------- WebView DOM 폴백

    @Test
    fun `정적 HTML과 API로 못 얻으면 WebView DOM 수집기로 내려가고 경로 접두사를 넘긴다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/30"] = "<html><head><title>SPA 껍데기</title></head><body><div id=app></div></body></html>"
        val dom = FakeDom(
            DynamicCollectResult.Collected(
                imageUrls = listOf(
                    "https://img.example.com/webtoon/10/30/s1.webp",
                    "https://img.example.com/static/icon.png",
                    "https://img.example.com/webtoon/10/30/s2.webp"
                ),
                displayedCount = 3,
                scrolls = 4,
                title = "SPA 회차"
            )
        )

        val outcome = registry(dom).extractImageUrls("${server.baseUrl}/webtoon/10/30")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.DYNAMIC_WEBVIEW, success!!.stage)
        assertEquals(
            listOf(
                "https://img.example.com/webtoon/10/30/s1.webp",
                "https://img.example.com/webtoon/10/30/s2.webp"
            ),
            success.value.images.map { it.url }
        )
        assertEquals("SPA 회차", success.value.title)
        assertEquals(3, success.value.expectedCount)
        assertEquals(CountSource.PAGE_DISPLAYED, success.value.expectedCountSource)
        assertEquals(1, dom.requests.size)
        assertEquals("${server.baseUrl}/webtoon/10/30", dom.requests.first().pageUrl)
        assertEquals("/webtoon/10/30/", dom.requests.first().imagePathPrefix)
    }

    @Test
    fun `WebView 수집기가 차단을 보고하면 브라우저 안내로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/31"] = "<html><body><div id=app></div></body></html>"
        val error = ErrorClassifier.classifyHttp(403, "${server.baseUrl}/webtoon/10/31", bodyHint = "captcha")
        val dom = FakeDom(
            DynamicCollectResult.Blocked(
                BrowserChallenge("${server.baseUrl}/webtoon/10/31", "${server.baseUrl}/webtoon/10/31", "127.0.0.1", "captcha", "br-1"),
                error
            )
        )

        val failure = registry(dom).extractImageUrls("${server.baseUrl}/webtoon/10/31") as ParseOutcome.Failure

        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, failure.error.category)
        assertTrue(failure.error.suggestsBrowser)
        assertFalse(failure.error.retryable)
    }

    @Test
    fun `수집기가 없고 정적 HTML에도 이미지가 없으면 NO_IMAGES로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/32"] = "<html><body><div id=app></div></body></html>"

        val failure = registry().extractImageUrls("${server.baseUrl}/webtoon/10/32") as ParseOutcome.Failure

        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, failure.error.category)
        assertEquals("NO_IMAGES", failure.error.causeCode)
    }

    // ---------------------------------------------------------------- 오류 분류

    @Test
    fun `회차 페이지 503은 세 번 시도한 뒤 SERVER_ERROR로 실패한다`() = runBlocking {
        server.pageStatusByPath["/webtoon/10/40"] = 503
        val waits = ArrayList<Long>()

        val failure = registry(waits = waits).extractImageUrls("${server.baseUrl}/webtoon/10/40") as ParseOutcome.Failure

        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure.error.category)
        assertTrue(failure.error.retryable)
        assertEquals(3, server.requestsTo("/webtoon/10/40").size)
        assertEquals(listOf(300L, 800L), waits)
    }

    @Test
    fun `회차 페이지 404는 재시도 없이 NOT_FOUND로 끝난다`() = runBlocking {
        server.pageStatusByPath["/webtoon/10/41"] = 404

        val failure = registry().extractImageUrls("${server.baseUrl}/webtoon/10/41") as ParseOutcome.Failure

        assertEquals(ViewerErrorCategory.NOT_FOUND, failure.error.category)
        assertFalse(failure.error.retryable)
        assertEquals(1, server.requestsTo("/webtoon/10/41").size)
    }

    @Test
    fun `Cloudflare 캡차 페이지는 재시도하지 않고 suggestsBrowser로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/webtoon/10/42"] =
            "<html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>"

        val failure = registry().extractImageUrls("${server.baseUrl}/webtoon/10/42") as ParseOutcome.Failure

        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, failure.error.category)
        assertTrue(failure.error.suggestsBrowser)
        assertFalse(failure.error.retryable)
        assertEquals(1, server.requestsTo("/webtoon/10/42").size)
    }

    // ---------------------------------------------------------------- 도메인 추적·주소 규칙

    @Test
    fun `마루마루 주소는 기본 숫자 도메인과 설정 origin을 따르고 소설 주소는 받지 않는다`() {
        val parser = MarumaruSpaParser(ParserTestSupport.origins(server))
        assertTrue(parser.canHandle("${server.baseUrl}/webtoon/10/20"))
        assertTrue(parser.canHandle("https://marumaru118.com/webtoon/10/20"))
        assertFalse(parser.canHandle("https://marumaru118.com/novel/48744/2383168"))
        assertFalse(parser.canHandle("https://example.com/webtoon/10/20"))
        assertFalse(parser.canHandle("${server.baseUrl}/api/webtoon/20"))
    }

    @Test
    fun `설정 origin이 바뀌면 마루마루도 새 도메인에서 페이지를 받는다`() = runBlocking {
        val serverA = LocalHttpServer()
        val serverB = LocalHttpServer()
        try {
            serverA.pageHtmlByPath["/webtoon/1/2"] = """<img src="https://img.example.com/webtoon/1/2/a.webp">"""
            serverB.pageHtmlByPath["/webtoon/1/2"] = """<img src="https://img.example.com/webtoon/1/2/b.webp">"""
            val origins = MutableSiteOrigins(mapOf(SiteIds.MARUMARU to serverA.baseUrl))
            val registry = SiteParserRegistry.create(origins = origins, fetcher = ParserTestSupport.fetcher())

            val first = registry.extractImageUrls("https://marumaru118.com/webtoon/1/2") as ParseOutcome.Success
            assertEquals("https://img.example.com/webtoon/1/2/a.webp", first.value.images.first().url)
            origins.set(SiteIds.MARUMARU, serverB.baseUrl)
            val second = registry.extractImageUrls("https://marumaru118.com/webtoon/1/2") as ParseOutcome.Success
            assertEquals("https://img.example.com/webtoon/1/2/b.webp", second.value.images.first().url)
            assertEquals(1, serverB.requestsTo("/webtoon/1/2").size)
        } finally {
            serverA.close()
            serverB.close()
        }
    }

    // ---------------------------------------------------------------- 순수 파서 함수

    @Test
    fun `parseImageUrls는 webtoon 경로의 이미지만 순서대로 중복 없이 거른다`() {
        val page = "https://marumaru118.com/webtoon/10/20"
        val text = """img: https://img.example.com/webtoon/10/20/a.webp,
            |https:\/\/img.example.com\/webtoon\/10\/20\/b.webp,
            |https://img.example.com/logo.png,
            |/webtoon/10/20/c.jpg,
            |https://img.example.com/webtoon/10/20/a.webp,
            |https://img.example.com/webtoon/10/21/other.webp""".trimMargin()
        val urls = MarumaruDomParser.parseImageUrls(text, page, "/webtoon/10/20/")
        assertEquals(
            listOf(
                "https://img.example.com/webtoon/10/20/a.webp",
                "https://img.example.com/webtoon/10/20/b.webp",
                "https://marumaru118.com/webtoon/10/20/c.jpg"
            ),
            urls
        )
        assertEquals("/webtoon/10/20/", MarumaruDomParser.imagePathPrefix(page))
        assertEquals("10" to "20", MarumaruDomParser.idsFromUrl(page))
    }

    @Test
    fun `findApiEndpoints는 같은 사이트의 이미지 회차 관련 api만 고른다`() {
        val page = "https://marumaru118.com/webtoon/10/20"
        val html = """
            <script>
              fetch("/api/login/check");
              fetch("/api/webtoon/episode/20?x=1");
              fetch("https://evil.example.com/api/episode/1");
              fetch("/api/comment/list/20");
              axios.get("/api/image/list/20");
            </script>
        """.trimIndent()
        val endpoints = MarumaruDomParser.findApiEndpoints(html, page, limit = 4)
        assertEquals(
            listOf(
                "https://marumaru118.com/api/webtoon/episode/20?x=1",
                "https://marumaru118.com/api/image/list/20"
            ),
            endpoints
        )
    }
}
