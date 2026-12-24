package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import com.kkabi.comicviewer.core.parser.ParserTestSupport.CONFIG_JS_COOK
import com.kkabi.comicviewer.core.parser.ParserTestSupport.CONFIG_JS_KMANA
import com.kkabi.comicviewer.core.parser.ParserTestSupport.COOK_API_JSON
import com.kkabi.comicviewer.core.parser.ParserTestSupport.COOK_API_JSON_10
import com.kkabi.comicviewer.core.parser.ParserTestSupport.COOK_PAGE_CLIENT_LOADED
import com.kkabi.comicviewer.core.parser.ParserTestSupport.COOK_PAGE_FOLDER2
import com.kkabi.comicviewer.core.parser.ParserTestSupport.KMANA_PAGE_FOLDER
import com.kkabi.comicviewer.core.parser.ParserTestSupport.KMANA_PAGE_HTML
import com.kkabi.comicviewer.core.parser.ParserTestSupport.KMANA_PAGE_HTML_30
import com.kkabi.comicviewer.core.source.ComicSiteSourceRegistry
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** 쿡마나·kmana 공통 계열 파서 검증(`LocalHttpServer` 목 HTTP). */
class CookKmanaParserTest {

    private lateinit var server: LocalHttpServer

    private val cookConfig = CONFIG_JS_COOK.replace("\"//www.", "\"https://www.")
    private val kmanaConfig = CONFIG_JS_KMANA.replace("\"//www.", "\"https://www.")

    @Before
    fun setUp() {
        server = LocalHttpServer()
        server.pageHtmlByPath["/js/config.js"] = cookConfig
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun registry(waits: MutableList<Long>? = null): SiteParserRegistry =
        ParserTestSupport.registry(server, fetcher = ParserTestSupport.fetcher(waits = waits))

    // ---------------------------------------------------------------- 쿡마나 API

    @Test
    fun `쿡마나 API JSON의 urls와 folder3로 dnsSrc2 kr 주소와 dnsSrc3 폴백을 만든다`() = runBlocking {
        server.pageHtmlByPath["/api/detail/1836471"] = COOK_API_JSON
        server.pageHtmlByPath["/detail/1836471"] = "<html><body></body></html>"

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1836471")

        assertTrue(outcome.toString(), outcome is ParseOutcome.Success)
        val success = outcome as ParseOutcome.Success
        assertEquals(ExtractionStage.API_JSON, success.stage)
        val value = success.value
        assertEquals(3, value.images.size)
        assertEquals(3, value.expectedCount)
        assertEquals(CountSource.API_COUNT, value.expectedCountSource)
        assertEquals(
            "https://www.pl3040.com/kr/07/37925/1836471/153044_e82f5b260feb.jpg",
            value.images.first().url
        )
        assertEquals(
            "https://www.pl4050.com/kr/07/37925/1836471/153044_e82f5b260feb.jpg",
            value.images.first().fallbackUrl
        )
        assertEquals("www.pl3040.com", value.images.first().cdnHost)
        assertEquals("www.pl4050.com", value.images.first().fallbackCdnHost)
        assertEquals(listOf(0, 1, 2), value.images.map { it.index })
        assertTrue(value.images.all { it.url.matches(Regex("""https://www\.pl3040\.com/kr/07/37925/1836471/[^/]+\.jpg""")) })
        assertFalse(value.images.any { it.url.contains("kr//") })
        assertEquals("오크의 술잔에 축복을 13화", value.title)
        assertEquals("오크의 술잔에 축복을", value.seriesTitle)
        assertEquals("37925", value.workId)
        assertEquals("1836471", value.episodeId)
        assertEquals("${server.baseUrl}/detail/1836424", value.prevUrl)
        assertNull(value.nextUrl)
        assertEquals("${server.baseUrl}/episode/37925", value.seriesKey)
        assertEquals(listOf("www.pl3040.com"), value.cdnHosts)

        // 실측: Referer·쿠키 없이 API와 config.js만 부르고 회차 페이지 HTML은 부르지 않는다.
        assertEquals(1, server.requestsTo("/api/detail/1836471").size)
        assertEquals(1, server.requestsTo("/js/config.js").size)
        assertTrue(server.requestsTo("/detail/1836471").isEmpty())
        assertNull(server.requestsTo("/api/detail/1836471").first().headers["cookie"])
    }

    @Test
    fun `쿡마나 API가 404면 정적 HTML의 임베드 스크립트 folder2 규칙으로 내려간다`() = runBlocking {
        server.pageHtmlByPath["/api/detail/555"] = """{"code":200,"msg":"success","data":null}"""
        server.pageHtmlByPath["/detail/555"] = COOK_PAGE_FOLDER2

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/555")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        val value = success.value
        assertEquals(2, value.images.size)
        assertEquals("https://www.pl3040.com/kr/03/999/555/001.jpg", value.images.first().url)
        assertEquals("https://www.pl4050.com/kr/03/999/555/001.jpg", value.images.first().fallbackUrl)
        assertEquals("테스트 5화", value.title)
        assertEquals("테스트 작품", value.seriesTitle)
        assertEquals(CountSource.PAGE_DISPLAYED, value.expectedCountSource)
        // API 1번 + 회차 페이지 1번 + config.js 1번
        assertEquals(1, server.requestsTo("/api/detail/555").size)
        assertEquals(1, server.requestsTo("/detail/555").size)
    }

    @Test
    fun `쿡마나 스크립트에 urls가 없으면 CDN의 실제 만화 경로 img만 정적 HTML 폴백으로 채택한다`() = runBlocking {
        server.pageHtmlByPath["/api/detail/777"] = """{"code":200,"data":null}"""
        server.pageHtmlByPath["/detail/777"] = """<html><head><title>이미지 페이지</title></head><body>
            <img src="https://www.pl3040.com/kr/07/37925/777/001.jpg">
            <img src="/image/icon-full-screen.png">
            <img src="//wwwimageup.angle777899.com/other/atoona/290x125(GIF)EUROSTAR.gif">
            <img src="/img/1.jpg">
            </body></html>"""

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/777")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        assertEquals(
            listOf("https://www.pl3040.com/kr/07/37925/777/001.jpg"),
            success.value.images.map { it.url }
        )
        assertEquals("이미지 페이지", success.value.title)
    }

    // ---------------------------------------------------------------- 쿡마나 클라이언트 로딩 상세 페이지(2026-12-24 실측)

    @Test
    fun `쿡마나 API와 config가 모두 실패하면 클라이언트 로딩 페이지의 광고 UI 13장을 성공으로 돌려주지 않는다`() = runBlocking {
        server.pageStatusByPath["/api/detail/1836471"] = 404
        server.pageStatusByPath["/js/config.js"] = 503
        server.pageHtmlByPath["/detail/1836471"] = COOK_PAGE_CLIENT_LOADED

        // 이 페이지의 원시 <img> 후보는 13장(UI 아이콘 3 + 광고 배너 10)이다 — 이전 코드는 이것을 Success로 돌려줬다.
        val raw = ComicSiteSourceRegistry.default().extractPages(COOK_PAGE_CLIENT_LOADED, "${server.baseUrl}/detail/1836471")
        assertEquals(13, raw.images.size)

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1836471")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure!!.error.category)
        assertTrue(failure.error.retryable)
        assertNull((outcome as? ParseOutcome.Success))
    }

    @Test
    fun `쿡마나 API가 urls를 줬는데 config가 실패하면 정적 HTML 폴백 없이 configError로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/api/detail/1836471"] = COOK_API_JSON_10
        server.pageStatusByPath["/js/config.js"] = 503
        server.pageHtmlByPath["/detail/1836471"] = COOK_PAGE_CLIENT_LOADED

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1836471")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure!!.error.category)
        assertEquals(503, failure.error.httpStatus)
        assertTrue(failure.error.retryable)
        // API가 urls를 준 경우에는 상세 HTML 정적 폴백을 시도하지 않는다.
        assertTrue(server.requestsTo("/detail/1836471").isEmpty())
        assertEquals(1, server.requestsTo("/api/detail/1836471").size)
    }

    @Test
    fun `쿡마나 API와 config가 정상이면 클라이언트 로딩 상세 HTML에서도 API 10장으로 성공한다`() = runBlocking {
        server.pageHtmlByPath["/api/detail/1836471"] = COOK_API_JSON_10
        server.pageHtmlByPath["/detail/1836471"] = COOK_PAGE_CLIENT_LOADED

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1836471")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.API_JSON, success!!.stage)
        val value = success.value
        assertEquals(10, value.images.size)
        assertEquals(10, value.expectedCount)
        assertEquals(CountSource.API_COUNT, value.expectedCountSource)
        assertEquals(
            "https://www.pl3040.com/kr/07/37925/1836471/153044_e82f5b260feb.jpg",
            value.images.first().url
        )
        assertEquals(
            "https://www.pl4050.com/kr/07/37925/1836471/153044_e82f5b260feb.jpg",
            value.images.first().fallbackUrl
        )
        assertEquals("https://www.pl3040.com/kr/07/37925/1836471/153047_d607c387bcc6.jpg", value.images.last().url)
        assertTrue(value.images.all { it.url.matches(Regex("""https://www\.pl3040\.com/kr/07/37925/1836471/[^/]+\.jpg""")) })
        assertTrue(value.images.none { it.url.contains("icon-") || it.url.contains("290x125") })
        assertEquals("오크의 술잔에 축복을 13화", value.title)
        assertEquals("37925", value.workId)
        assertEquals("1836471", value.episodeId)
        assertEquals("${server.baseUrl}/detail/1836567", value.nextUrl)
        assertEquals(listOf("www.pl3040.com"), value.cdnHosts)
        assertEquals(1, server.requestsTo("/api/detail/1836471").size)
        assertEquals(1, server.requestsTo("/js/config.js").size)
        assertTrue(server.requestsTo("/detail/1836471").isEmpty())
    }

    @Test
    fun `쿡마나 API 503은 세 번 시도한 뒤 SERVER_ERROR로 실패한다`() = runBlocking {
        server.pageStatusByPath["/api/detail/1836471"] = 503
        server.pageHtmlByPath["/detail/1836471"] = "<html><body></body></html>"
        val waits = ArrayList<Long>()

        val outcome = registry(waits).extractImageUrls("${server.baseUrl}/detail/1836471")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure!!.error.category)
        assertEquals(503, failure.error.httpStatus)
        assertTrue(failure.error.retryable)
        assertEquals(ViewerErrorScope.SITE_CONNECTION, failure.error.scope)
        assertEquals(3, server.requestsTo("/api/detail/1836471").size)
        // RetryPolicy.viewer(): 300ms → 800ms
        assertEquals(listOf(300L, 800L), waits)
    }

    @Test
    fun `쿡마나 API 404와 회차 페이지 404는 재시도 없이 NOT_FOUND로 끝난다`() = runBlocking {
        server.pageStatusByPath["/api/detail/404"] = 404
        server.pageStatusByPath["/detail/404"] = 404

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/404")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.NOT_FOUND, failure!!.error.category)
        assertEquals(404, failure.error.httpStatus)
        assertFalse(failure.error.retryable)
        assertEquals(1, server.requestsTo("/api/detail/404").size)
        assertFalse(failure.error.safeSummary.contains("/detail/404"))
    }

    @Test
    fun `쿡마나 회차 페이지가 Cloudflare 차단이면 브라우저 안내로 실패한다`() = runBlocking {
        server.pageStatusByPath["/api/detail/888"] = 404
        server.pageHtmlByPath["/detail/888"] =
            "<html><head><title>Just a moment...</title></head><body>Checking your browser before accessing</body></html>"

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/888")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, failure!!.error.category)
        assertTrue(failure.error.suggestsBrowser)
        assertFalse(failure.error.retryable)
    }

    @Test
    fun `쿡마나 API data가 null이고 페이지에 이미지가 없으면 PARSE_OR_EMPTY NO_IMAGES`() = runBlocking {
        server.pageHtmlByPath["/api/detail/999"] = """{"code":200,"msg":"success","data":null}"""
        server.pageHtmlByPath["/detail/999"] = "<html><body>빈 페이지</body></html>"

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/999")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, failure!!.error.category)
        assertEquals("NO_IMAGES", failure.error.causeCode)
    }

    // ---------------------------------------------------------------- kmana

    @Test
    fun `kmana 회차 페이지 스크립트의 folder2로 dnsSrc2 주소와 dnsSrc3 폴백을 만든다`() = runBlocking {
        server.pageHtmlByPath["/js/config.js"] = kmanaConfig
        server.pageHtmlByPath["/detail/1/252"] = KMANA_PAGE_HTML

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1/252")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        val value = success.value
        assertEquals(3, value.images.size)
        assertEquals(
            "https://www.pl3040.com/kr/03/1/252/1475296885164.jpg",
            value.images.first().url
        )
        assertEquals(
            "https://www.pl4050.com/kr/03/1/252/1475296885164.jpg",
            value.images.first().fallbackUrl
        )
        assertEquals("www.pl3040.com", value.images.first().cdnHost)
        assertEquals("www.pl4050.com", value.images.first().fallbackCdnHost)
        assertEquals(3, value.expectedCount)
        assertEquals(CountSource.PAGE_DISPLAYED, value.expectedCountSource)
        assertEquals("열혈강호 488화", value.title)
        assertEquals("열혈강호", value.seriesTitle)
        assertEquals("1", value.workId)
        assertEquals("252", value.episodeId)
        assertEquals("${server.baseUrl}/detail/1/251", value.prevUrl)
        assertEquals("${server.baseUrl}/detail/1/253", value.nextUrl)
        assertEquals("${server.baseUrl}/detail/1", value.seriesKey)
        assertEquals(listOf("www.pl3040.com", "www.pl4050.com"), value.cdnHosts)
        // kmana는 실측에 API 경로가 없으므로 API를 부르지 않는다(하드코딩 금지).
        assertTrue(server.requestsTo("/api/detail/1/252").isEmpty())
        assertTrue(server.requestsTo("/api/detail/252").isEmpty())
        assertEquals(1, server.requestsTo("/detail/1/252").size)
        assertEquals(1, server.requestsTo("/js/config.js").size)
    }

    @Test
    fun `kmana 실서버 30장 페이지는 정적 HTML 단계에서 30장을 그대로 성공으로 읽는다`() = runBlocking {
        server.pageHtmlByPath["/js/config.js"] = kmanaConfig
        server.pageHtmlByPath["/detail/1/252"] = KMANA_PAGE_HTML_30

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1/252")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        val value = success.value
        assertEquals(30, value.images.size)
        assertEquals(30, value.expectedCount)
        assertEquals(CountSource.PAGE_DISPLAYED, value.expectedCountSource)
        assertEquals("https://www.pl3040.com/kr/03/1/252/1475296885164.jpg", value.images.first().url)
        assertEquals("https://www.pl4050.com/kr/03/1/252/1475296885164.jpg", value.images.first().fallbackUrl)
        assertEquals("https://www.pl3040.com/kr/03/1/252/1475297186353.jpg", value.images.last().url)
        assertEquals("열혈강호 488화", value.title)
        assertEquals("1", value.workId)
        assertEquals("252", value.episodeId)
        assertEquals(1, server.requestsTo("/detail/1/252").size)
        assertEquals(1, server.requestsTo("/js/config.js").size)
    }

    @Test
    fun `kmana folder 경로는 dnsSrc의 image_pst-123 주소를 쓰고 폴백이 없다`() = runBlocking {
        server.pageHtmlByPath["/js/config.js"] = kmanaConfig
        server.pageHtmlByPath["/detail/7/10"] = KMANA_PAGE_FOLDER

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/7/10")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        val value = success!!.value
        assertEquals("https://www.11angle.net/image_pst-123/f1/7/001.jpg", value.images.first().url)
        assertNull(value.images.first().fallbackUrl)
        assertEquals(listOf("www.11angle.net"), value.cdnHosts)
        assertEquals("www.11angle.net", value.images.first().cdnHost)
    }

    @Test
    fun `kmana 회차 페이지 503은 세 번 시도한 뒤 SERVER_ERROR로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/js/config.js"] = kmanaConfig
        server.pageStatusByPath["/detail/1/252"] = 503
        val waits = ArrayList<Long>()

        val outcome = registry(waits).extractImageUrls("${server.baseUrl}/detail/1/252")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure!!.error.category)
        assertEquals(503, failure.error.httpStatus)
        assertTrue(failure.error.retryable)
        assertEquals(3, server.requestsTo("/detail/1/252").size)
        assertEquals(listOf(300L, 800L), waits)
    }

    @Test
    fun `kmana 회차 페이지가 차단 문구면 브라우저 안내로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/js/config.js"] = kmanaConfig
        server.pageHtmlByPath["/detail/1/300"] =
            "<html><head><title>Attention Required! | Cloudflare</title></head><body>just a moment</body></html>"

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1/300")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertTrue(failure!!.error.suggestsBrowser)
        assertFalse(failure.error.retryable)
    }

    @Test
    fun `kmana config js 요청이 실패하면 CONFIG 관련 서버 오류로 알린다`() = runBlocking {
        server.pageStatusByPath["/js/config.js"] = 503
        server.pageHtmlByPath["/detail/1/252"] = KMANA_PAGE_HTML

        val outcome = registry().extractImageUrls("${server.baseUrl}/detail/1/252")

        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.SERVER_ERROR, failure!!.error.category)
        assertTrue(failure.error.retryable)
    }

    // ---------------------------------------------------------------- 목록

    @Test
    fun `쿡마나는 목록 미지원을 분류된 실패로 돌려준다`() = runBlocking {
        val parser = CookManaSiteParser(ParserTestSupport.origins(server))
        val ctx = ParserContext(fetcher = ParserTestSupport.fetcher(), origin = server.baseUrl)
        val outcome = parser.listWorks("${server.baseUrl}/", ctx)
        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, failure!!.error.category)
        assertEquals("WORKS_UNSUPPORTED", failure.error.causeCode)
        assertTrue(server.requests.isEmpty())
    }

    @Test
    fun `kmana와 마루마루도 아직 실측되지 않은 작품 목록은 UNSUPPORTED_SITE로 돌려준다`() = runBlocking {
        val origins = ParserTestSupport.origins(server)
        val fetcher = ParserTestSupport.fetcher()
        val kmana = KmanaSiteParser(origins).listWorks("${server.baseUrl}/", ParserContext(fetcher, origin = server.baseUrl))
        val maru = MarumaruSpaParser(origins).listWorks("${server.baseUrl}/webtoon/1", ParserContext(fetcher, origin = server.baseUrl))
        assertEquals("WORKS_UNSUPPORTED", (kmana as ParseOutcome.Failure).error.causeCode)
        assertEquals("WORKS_UNSUPPORTED", (maru as ParseOutcome.Failure).error.causeCode)
        val maruEpisodes = MarumaruSpaParser(origins)
            .listEpisodes("${server.baseUrl}/webtoon/1", ParserContext(fetcher, origin = server.baseUrl))
        assertEquals("EPISODES_UNSUPPORTED", (maruEpisodes as ParseOutcome.Failure).error.causeCode)
    }

    @Test
    fun `쿡마나 회차 목록은 api detail-paging 응답을 읽는다`() = runBlocking {
        server.pageHtmlByPath["/api/detail-paging/37925"] =
            """{"code":200,"msg":"success","data":[{"id":"1835480","title":"오크의 술잔에 축복을 1화"},{"id":"1835499","title":"오크의 술잔에 축복을 2화"}]}"""

        val outcome = registry().listEpisodes("${server.baseUrl}/episode/37925")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.API_JSON, success!!.stage)
        val list = success.value
        assertEquals("37925", list.workId)
        assertEquals(2, list.episodes.size)
        assertEquals("${server.baseUrl}/detail/1835480", list.episodes.first().url)
        assertEquals("오크의 술잔에 축복을 1화", list.episodes.first().title)
        assertEquals(1, list.episodes.first().number)
        assertEquals(2, list.episodes.last().number)
    }

    @Test
    fun `쿡마나 회차 목록 API가 비면 EMPTY_EPISODE_LIST로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/api/detail-paging/37925"] = """{"code":200,"msg":"success","data":[]}"""
        val outcome = registry().listEpisodes("${server.baseUrl}/episode/37925")
        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals("EMPTY_EPISODE_LIST", failure!!.error.causeCode)
    }

    @Test
    fun `kmana 회차 목록은 작품 페이지의 detail 링크를 읽는다`() = runBlocking {
        server.pageHtmlByPath["/episode/1/1/1"] =
            """<html><body>
                <a href="/detail/1/1693175">488화</a>
                <a href="/detail/1/1695229">489화</a>
                <a href="/detail/1/1695229">489화 중복</a>
                <a href="/detail/2/777">다른 작품</a>
                <a href="/notice/1">공지</a>
              </body></html>"""

        val outcome = registry().listEpisodes("${server.baseUrl}/detail/1/252")

        val success = outcome as? ParseOutcome.Success
        assertNotNull(outcome.toString(), success)
        assertEquals(ExtractionStage.STATIC_HTML, success!!.stage)
        val list = success.value
        assertEquals("1", list.workId)
        assertEquals(2, list.episodes.size)
        assertEquals("${server.baseUrl}/detail/1/1693175", list.episodes.first().url)
        assertEquals("488화", list.episodes.first().title)
        assertEquals(488, list.episodes.first().number)
        assertEquals(1, server.requestsTo("/episode/1/1/1").size)
    }

    @Test
    fun `kmana 회차 목록 페이지에 링크가 없으면 EMPTY_EPISODE_LIST로 실패한다`() = runBlocking {
        server.pageHtmlByPath["/episode/1/1/1"] = "<html><body>링크 없음</body></html>"
        val outcome = registry().listEpisodes("${server.baseUrl}/detail/1/252")
        val failure = outcome as? ParseOutcome.Failure
        assertNotNull(outcome.toString(), failure)
        assertEquals("EMPTY_EPISODE_LIST", failure!!.error.causeCode)
    }

    @Test
    fun `주소가 잘못되면 UNSUPPORTED_SITE로 분류한다`() = runBlocking {
        val failure = registry().extractImageUrls("${server.baseUrl}/detail/not-a-number") as ParseOutcome.Failure
        assertNotNull(failure)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, failure.error.category)
        val unknown = registry().extractImageUrls("https://example.org/watch/1") as ParseOutcome.Failure
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, unknown.error.category)
    }

    // ---------------------------------------------------------------- 도메인 변경(Cook/Kmana)

    @Test
    fun `설정 origin이 바뀌면 요청과 config js CDN이 새 origin을 따라가고 캐시를 무효화한다`() = runBlocking {
        val serverA = LocalHttpServer()
        val serverB = LocalHttpServer()
        try {
            serverA.pageHtmlByPath["/js/config.js"] = cookConfig
            serverA.pageHtmlByPath["/api/detail/1"] =
                """{"code":200,"data":{"id":"1","urls":"a.jpg,","folder3":"/05/9/1","parentId":"9","parentTitle":"작품A","title":"1화"}}"""
            serverB.pageHtmlByPath["/js/config.js"] = cookConfig.replace("pl3040", "cdn-b").replace("pl4050", "cdn-b2")
            serverB.pageHtmlByPath["/api/detail/1"] =
                """{"code":200,"data":{"id":"1","urls":"b.jpg,","folder3":"/05/9/1","parentId":"9","parentTitle":"작품B","title":"1화"}}"""

            val origins = MutableSiteOrigins(mapOf(SiteIds.COOKMANA to serverA.baseUrl))
            val fetcher = ParserTestSupport.fetcher()
            val registry = SiteParserRegistry.create(origins = origins, fetcher = fetcher)
            // 주소는 기본 도메인 그대로 — 설정 origin이 어디를 가리키는지에 따라 요청이 바뀐다.
            val pageUrl = "https://cookmana.com/detail/1"

            val first = registry.extractImageUrls(pageUrl) as ParseOutcome.Success
            assertEquals("https://www.pl3040.com/kr/05/9/1/a.jpg", first.value.images.first().url)
            assertEquals(1, serverA.requestsTo("/api/detail/1").size)
            assertEquals(1, serverA.requestsTo("/js/config.js").size)
            assertTrue(serverB.requests.isEmpty())

            // 같은 주소·같은 캐시로 origin만 바꾸면 새 서버로 가고 config.js를 다시 받는다.
            origins.set(SiteIds.COOKMANA, serverB.baseUrl)
            val second = registry.extractImageUrls(pageUrl) as ParseOutcome.Success
            assertEquals("https://www.cdn-b.com/kr/05/9/1/b.jpg", second.value.images.first().url)
            assertEquals(1, serverB.requestsTo("/api/detail/1").size)
            assertEquals(1, serverB.requestsTo("/js/config.js").size)
            assertEquals(1, serverA.requestsTo("/api/detail/1").size)

            // A로 되돌리면 캐시가 무효화돼 A의 config.js를 다시 받는다.
            origins.set(SiteIds.COOKMANA, serverA.baseUrl)
            val back = registry.extractImageUrls(pageUrl) as ParseOutcome.Success
            assertEquals("https://www.pl3040.com/kr/05/9/1/a.jpg", back.value.images.first().url)
            assertEquals(2, serverA.requestsTo("/js/config.js").size)
        } finally {
            serverA.close()
            serverB.close()
        }
    }

    @Test
    fun `kmana도 설정 origin이 바뀌면 새 도메인에서 페이지와 config js를 받는다`() = runBlocking {
        val serverA = LocalHttpServer()
        val serverB = LocalHttpServer()
        try {
            serverA.pageHtmlByPath["/js/config.js"] = kmanaConfig
            serverA.pageHtmlByPath["/detail/1/252"] = KMANA_PAGE_HTML
            serverB.pageHtmlByPath["/js/config.js"] = kmanaConfig.replace("pl3040", "cdn-b")
            serverB.pageHtmlByPath["/detail/1/252"] = KMANA_PAGE_HTML

            val origins = MutableSiteOrigins(mapOf(SiteIds.KMANA to serverA.baseUrl))
            val registry = SiteParserRegistry.create(origins = origins, fetcher = ParserTestSupport.fetcher())
            val pageUrl = "https://kmana10.net/detail/1/252"

            val first = registry.extractImageUrls(pageUrl) as ParseOutcome.Success
            assertEquals("https://www.pl3040.com/kr/03/1/252/1475296885164.jpg", first.value.images.first().url)
            origins.set(SiteIds.KMANA, serverB.baseUrl)
            val second = registry.extractImageUrls(pageUrl) as ParseOutcome.Success
            assertEquals("https://www.cdn-b.com/kr/03/1/252/1475296885164.jpg", second.value.images.first().url)
            assertEquals(1, serverB.requestsTo("/detail/1/252").size)
            assertEquals(1, serverB.requestsTo("/js/config.js").size)
        } finally {
            serverA.close()
            serverB.close()
        }
    }
}
