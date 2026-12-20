package com.kkabi.comicviewer.core.parser

import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.parser.ParserTestSupport.CONFIG_JS_COOK
import com.kkabi.comicviewer.core.parser.ParserTestSupport.CONFIG_JS_KMANA
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** `config.js` 파싱·CDN 정규화·origin별 캐시 무효화 검증. */
class ConfigJsTest {

    // ---------------------------------------------------------------- ConfigJsParser

    @Test
    fun `kmana 실측 config js에서 dnsSrc 셋을 읽고 주석 줄은 무시한다`() {
        val config = ConfigJsParser.parse(CONFIG_JS_KMANA, "https://kmana10.net")
        assertNotNull(config)
        assertEquals("https://www.11angle.net", config!!.dnsSrc)
        assertEquals("https://www.pl3040.com", config.dnsSrc2)
        assertEquals("https://www.pl4050.com", config.dnsSrc3)
        assertEquals("kmana", config.siteName)
    }

    @Test
    fun `export 없는 const와 홑따옴표도 읽는다`() {
        val text = "const dnsSrc = '//cdn1.example.com/';\nlet dnsSrc2 = \"//cdn2.example.com/\";"
        val config = ConfigJsParser.parse(text, "https://site.example.com")!!
        assertEquals("https://cdn1.example.com", config.dnsSrc)
        assertEquals("https://cdn2.example.com", config.dnsSrc2)
        assertNull(config.dnsSrc3)
    }

    @Test
    fun `dnsSrc2를 dnsSrc3로 같은 파일 이름 폴백 주소를 만든다`() {
        val config = ConfigJsParser.parse(CONFIG_JS_KMANA, "https://kmana10.net")!!
        val primary = "https://www.pl3040.com/kr/03/1/252/1475296885164.jpg"
        assertEquals("https://www.pl4050.com/kr/03/1/252/1475296885164.jpg", config.cdnFallbackFor(primary))
        assertNull(config.cdnFallbackFor("https://www.11angle.net/image_pst-123/f1/1/a.jpg"))
        assertEquals("www.pl3040.com", config.cdnHostOf(primary))
    }

    @Test
    fun `https origin에서는 http CDN 주소를 버리고 cook의 http dnsSrc는 비어 있다`() {
        val config = ConfigJsParser.parse(CONFIG_JS_COOK, "https://cookmana.com")!!
        assertNull(config.dnsSrc)
        assertEquals("https://www.pl3040.com", config.dnsSrc2)
        assertEquals("https://www.pl4050.com", config.dnsSrc3)
    }

    @Test
    fun `사설 로컬 비정상 호스트와 쿼리 사용자 정보가 붙은 CDN은 버린다`() {
        val origin = "https://cookmana.com"
        assertNull(ConfigJsParser.normalizeCdnBase("//192.168.0.5/cdn/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://10.1.2.3/cdn/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://127.0.0.1/cdn/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://localhost/cdn/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://cdn.localhost/cdn/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://cdn.example.com/?a=1", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("https://user:pass@cdn.example.com/", origin))
        assertNull(ConfigJsParser.normalizeCdnBase("javascript:alert(1)", origin))
        // 정상 https 공개 호스트는 경로·끝 슬래시를 정리해 채택
        assertEquals(
            "https://www.pl3040.com/cdn",
            ConfigJsParser.normalizeCdnBase("//www.pl3040.com/cdn/", origin)
        )
    }

    @Test
    fun `dnsSrc가 하나도 없으면 null`() {
        assertNull(ConfigJsParser.parse("export const siteName = \"kmana\";", "https://kmana10.net"))
        assertNull(ConfigJsParser.parse("", "https://kmana10.net"))
    }

    // ---------------------------------------------------------------- SiteConfigCache

    private class CountingFetcher : PageFetcher {
        val urls = ArrayList<String>()
        var fail = false
        override suspend fun get(url: String, headers: Map<String, String>, accept: String?): FetchOutcome {
            urls.add(url)
            if (fail) {
                return FetchOutcome.Failure(
                    com.kkabi.comicviewer.core.error.ErrorClassifier.classifyHttp(503, url)
                )
            }
            val dns = if (url.contains("origin-a")) "//cdn-a.example.com/" else "//cdn-b.example.com/"
            val body = "export const dnsSrc2 = \"$dns\";\nexport const dnsSrc = \"//cdn-src.example.com/\";"
            return FetchOutcome.Success(FetchResult(url, 200, body, "text/javascript"))
        }
    }

    private fun context(origin: String, fetcher: PageFetcher, cache: SiteConfigCache) = ParserContext(
        fetcher = fetcher,
        origin = origin,
        configCache = cache
    )

    @Test
    fun `같은 origin은 캐시에서 쓰고 origin이 바뀌면 즉시 새로 받는다`() = runBlocking {
        val fetcher = CountingFetcher()
        val cache = SiteConfigCache()
        val ctxA = context("https://origin-a.test", fetcher, cache)
        val ctxB = context("https://origin-b.test", fetcher, cache)

        val first = cache.loadOrThrow(ctxA)
        val second = cache.loadOrThrow(ctxA)
        assertEquals("https://cdn-a.example.com", first.dnsSrc2)
        assertEquals(first, second)
        assertEquals(1, fetcher.urls.count { it == "https://origin-a.test/js/config.js" })

        val fromB = cache.loadOrThrow(ctxB)
        assertEquals("https://cdn-b.example.com", fromB.dnsSrc2)
        assertEquals(1, fetcher.urls.count { it == "https://origin-b.test/js/config.js" })

        // A로 되돌리면 B 캐시 때문에 A도 다시 받는다(도메인 변경 시 캐시 무효화).
        cache.loadOrThrow(ctxA)
        assertEquals(2, fetcher.urls.count { it == "https://origin-a.test/js/config.js" })
    }

    @Test
    fun `originRevision이 바뀌면 같은 origin 캐시도 무효화된다`() {
        val cache = SiteConfigCache(ttlMillis = 60_000L, now = { 1_000L })
        val config = ConfigJs("https://origin-a.test", dnsSrc2 = "https://cdn-a.example.com")
        cache.put("https://origin-a.test", revision = 5L, config = config)
        assertEquals(config, cache.get("https://origin-a.test", 5L))
        assertNull(cache.get("https://origin-a.test", 6L))
    }

    @Test
    fun `TTL이 지나면 캐시를 버린다`() {
        val cache = SiteConfigCache(ttlMillis = 100L, now = { current })
        val config = ConfigJs("https://origin-a.test", dnsSrc2 = "https://cdn-a.example.com")
        cache.put("https://origin-a.test", 0L, config)
        current = 1_050L
        assertEquals(config, cache.get("https://origin-a.test", 0L))
        current = 1_200L
        assertNull(cache.get("https://origin-a.test", 0L))
    }

    private var current = 1_000L

    @Test
    fun `config js 요청이 실패하면 분류된 오류로 알린다`() = runBlocking {
        val fetcher = CountingFetcher().apply { fail = true }
        val ctx = context("https://origin-a.test", fetcher, SiteConfigCache())
        val thrown = runCatching { SiteConfigCache().loadOrThrow(ctx) }.exceptionOrNull()
        assertTrue(thrown is SiteParserFailure)
        val viewerError = (thrown as SiteParserFailure).error
        assertEquals(ViewerErrorCategory.SERVER_ERROR, viewerError.category)
        assertEquals(503, viewerError.httpStatus)
        assertTrue(viewerError.retryable)
        // 가짜 PageFetcher는 스스로 재시도하지 않는다(재시도는 OkHttpPageFetcher 몫 — HTTP 테스트에서 고정).
        assertEquals(1, fetcher.urls.size)
    }

    @Test
    fun `config js에 dnsSrc가 없으면 CONFIG_MISSING 오류`() = runBlocking {
        val fetcher = object : PageFetcher {
            override suspend fun get(url: String, headers: Map<String, String>, accept: String?): FetchOutcome =
                FetchOutcome.Success(FetchResult(url, 200, "export const siteName = \"x\";", "text/javascript"))
        }
        val ctx = context("https://origin-a.test", fetcher, SiteConfigCache())
        val thrown = runCatching { SiteConfigCache().loadOrThrow(ctx) }.exceptionOrNull()
        assertTrue(thrown is SiteParserFailure)
        val error = (thrown as SiteParserFailure).error
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, error.category)
        assertEquals("CONFIG_MISSING", error.causeCode)
    }
}
