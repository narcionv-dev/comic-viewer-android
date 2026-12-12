package com.kkabi.comicviewer.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 사이트 소스 레지스트리 검증.
 *
 * 네트워크 없이 HTML 문자열만으로 돌아간다. 확인하는 것:
 * - 범용 소스의 다단계 파이프라인(난독 `data-*` → 지연 로딩 속성 → srcset → src)
 * - 자리표시자·숨김·아이콘 제외, 상대 주소 절대화, 중복 제거
 * - 마나토끼형 `data_attribute` 난독 속성과 게시판 주소 정규화
 * - 레지스트리가 전용 소스 → 범용 소스 순으로 고르는지
 */
class ComicSourceRegistryTest {

    private val generic = GenericComicSiteSource()
    private val manatoki = ManatokiComicSiteSource()
    private val registry = ComicSiteSourceRegistry.default()

    // ---------------------------------------------------------------- 범용 소스

    @Test
    fun `data original과 data src를 먼저 쓰고 src는 마지막이다`() {
        val html = """
            <html><body>
              <img src="/thumb/1.jpg" data-src="/comic/1/001.jpg">
              <img data-original="https://cdn.example.com/comic/1/002.jpg">
              <img src="/comic/1/001.jpg">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(
            listOf(
                "https://example.com/comic/1/001.jpg",
                "https://cdn.example.com/comic/1/002.jpg"
            ),
            pages.images.map { it.url }
        )
        assertTrue(pages.images.all { it.sourceId == "generic" })
    }

    @Test
    fun `이름이 바뀌는 data 속성에서 이미지 주소를 찾는다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif" data-a1b2c3="/data/1/001.jpg">
              <img src="/img/blank.gif" data-a1b2c3="/data/1/002.jpg">
              <img src="/img/blank.gif" data-a1b2c3="/data/1/003.jpg">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://site.example/comic/1")

        assertEquals(3, pages.images.size)
        assertEquals("https://site.example/data/1/001.jpg", pages.images.first().url)
        assertEquals("https://site.example/data/1/003.jpg", pages.images.last().url)
    }

    @Test
    fun `srcset의 첫 후보를 쓴다`() {
        val html = """<html><body><img srcset="/img/small.jpg 1x, /img/large.jpg 2x"></body></html>"""

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(listOf("https://example.com/img/small.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `자리표시자와 아이콘 로고는 거른다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif">
              <img src="/img/spacer.png">
              <img src="/img/cang/loading.gif">
              <img src="/static/logo.png">
              <img src="/favicon.ico">
              <img src="/img/1x1.png">
              <img src="/comic/1/001.jpg">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(listOf("https://example.com/comic/1/001.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `display none 안에 숨은 이미지는 뺀다`() {
        val html = """
            <html><body>
              <div style="display:none"><img src="/comic/1/ad.jpg"></div>
              <div style="visibility: hidden"><img src="/comic/1/hidden.jpg"></div>
              <img src="/comic/1/001.jpg">
              <span hidden><img src="/comic/1/hidden2.jpg"></span>
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(listOf("https://example.com/comic/1/001.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `같은 그림은 캐시 쿼리가 달라도 한 번만 담는다`() {
        val html = """
            <html><body>
              <img src="/comic/1/001.jpg?v=1">
              <img src="/comic/1/001.jpg?v=2">
              <img src="/comic/1/002.jpg">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(
            listOf("https://example.com/comic/1/001.jpg?v=1", "https://example.com/comic/1/002.jpg"),
            pages.images.map { it.url }
        )
    }

    @Test
    fun `1x2 픽셀 이미지는 뺀다`() {
        val html = """
            <html><body>
              <img src="/comic/1/pixel.jpg" width="1" height="1">
              <img src="/comic/1/001.jpg" width="800">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(listOf("https://example.com/comic/1/001.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `주소가 없는 img와 data URI는 건너뛴다`() {
        val html = """
            <html><body>
              <img>
              <img src="data:image/png;base64,AAAA">
              <img src="javascript:void(0)">
              <img src="/comic/1/001.jpg">
            </body></html>
        """.trimIndent()

        val pages = generic.extractPages(html, "https://example.com/comic/1")

        assertEquals(listOf("https://example.com/comic/1/001.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `referer와 UA가 담긴 요청을 만든다`() {
        val request = generic.buildRequest("https://example.com/comic/1", "https://cdn.example.com/1.jpg")

        assertEquals("https://cdn.example.com/1.jpg", request.url)
        assertEquals("https://example.com/comic/1", request.headers["Referer"])
        assertEquals(GenericComicSiteSource.DEFAULT_USER_AGENT, request.headers["User-Agent"])
        assertTrue(request.headers["Accept"].orEmpty().startsWith("image/"))
    }

    // ---------------------------------------------------------------- 마나토끼

    @Test
    fun `마나토끼 주소만 전용 소스가 맡는다`() {
        assertTrue(manatoki.canHandle("https://manatoki123.com/comic/1"))
        assertTrue(manatoki.canHandle("https://newtoki456.net/comic/77"))
        assertFalse(manatoki.canHandle("https://example.com/comic/1"))
    }

    @Test
    fun `data attribute 해시 속성에서 이미지를 뽑는다`() {
        val html = """
            <html><head><script>
              var data_attribute = 'z9y8x7';
            </script></head><body>
              <img src="/img/blank.gif" data-z9y8x7="/data/aa/001.jpg">
              <img src="/img/blank.gif" data-z9y8x7="/data/aa/002.jpg">
              <img src="/img/cang/loading.gif">
              <div style="display:none"><img src="/data/aa/ad.jpg"></div>
              <img src="/img/blank.gif" data-z9y8x7="/data/aa/003.jpg">
            </body></html>
        """.trimIndent()

        val pages = manatoki.extractPages(html, "https://manatoki123.com/comic/77")

        assertEquals(
            listOf(
                "https://manatoki123.com/data/aa/001.jpg",
                "https://manatoki123.com/data/aa/002.jpg",
                "https://manatoki123.com/data/aa/003.jpg"
            ),
            pages.images.map { it.url }
        )
        assertTrue(pages.images.all { it.sourceId == "manatoki" })
    }

    @Test
    fun `해시가 없어도 이미지처럼 생긴 data 속성을 쓴다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif" data-lazy="/data/bb/001.jpg">
              <img src="/img/blank.gif" data-original-src="/data/bb/002.jpg">
            </body></html>
        """.trimIndent()

        val pages = manatoki.extractPages(html, "https://manatoki123.com/comic/5")

        assertEquals(2, pages.images.size)
    }

    @Test
    fun `게시판 주소를 회차 주소로 바꾼다`() {
        assertEquals(
            "https://manatoki123.com/comic/12345",
            manatoki.resolve("https://manatoki123.com/board.php?bo_table=comic&wr_id=12345")
        )
        assertEquals(
            "https://manatoki123.com/comic/12345",
            manatoki.resolve("manatoki123.com/comic/12345")
        )
    }

    @Test
    fun `전용 소스는 동시성과 초당 요청 상한을 스스로 정한다`() {
        assertEquals(4, manatoki.maxConcurrent)
        assertEquals(4.0, manatoki.maxPerSecond, 0.0001)
        assertTrue(manatoki.browserRequirement().mayNeedBrowser)
        assertTrue(
            manatoki.browserRequirement().challengeMarkers.isNotEmpty()
        )
    }

    // ---------------------------------------------------------------- 레지스트리

    @Test
    fun `주소에 맞는 전용 소스를 고르고 없으면 범용으로 떨어진다`() {
        assertEquals("manatoki", registry.forUrl("https://manatoki123.com/comic/1").id)
        assertEquals("generic", registry.forUrl("https://example.com/comic/1").id)
    }

    @Test
    fun `전용 소스가 이미지를 못 찾으면 범용 소스가 이어받는다`() {
        // 사이트 개편으로 전용 규칙이 깨진 상황: 전용 소스는 빈 결과, 범용 소스는 찾는다.
        val broken = object : ComicSiteSource {
            override val id: String = "broken"
            override fun canHandle(url: String): Boolean = true
            override fun resolve(url: String): String = url
            override fun extractPages(html: String, baseUrl: String): ComicPageExtraction =
                ComicPageExtraction(id, null, emptyList())

            override fun buildRequest(pageUrl: String, imageUrl: String): SiteRequest = SiteRequest(imageUrl)
            override fun dedupeKey(url: String): String = ComicUrls.dedupeKey(url)
            override fun browserRequirement(): BrowserRequirement = BrowserRequirement.NONE
        }
        val custom = ComicSiteSourceRegistry(listOf(broken, GenericComicSiteSource()))
        val html = """<html><body><img src="/data/cc/001.jpg"><img src="/data/cc/002.jpg"></body></html>"""

        val pages = custom.extractPages(html, "https://manatoki123.com/comic/1")

        assertEquals("generic", pages.sourceId)
        assertEquals(2, pages.images.size)
    }

    @Test
    fun `전용 소스가 찾으면 그 결과를 쓴다`() {
        val html = """
            <html><head><script>var data_attribute = 'hash01';</script></head>
            <body><img src="/img/blank.gif" data-hash01="/data/aa/001.jpg"></body></html>
        """.trimIndent()

        val pages = registry.extractPages(html, "https://manatoki123.com/comic/1")

        assertEquals("manatoki", pages.sourceId)
        assertEquals(listOf("https://manatoki123.com/data/aa/001.jpg"), pages.images.map { it.url })
    }

    @Test
    fun `레지스트리가 소스 요청 헤더와 브라우저 요구를 넘겨준다`() {
        val request = registry.buildRequest("https://manatoki123.com/comic/1", "https://manatoki123.com/data/1.jpg")
        assertEquals("https://manatoki123.com/comic/1", request.headers["Referer"])

        assertTrue(registry.browserRequirement("https://manatoki123.com/comic/1").mayNeedBrowser)
        assertTrue(registry.browserRequirement("https://example.com/comic/1").mayNeedBrowser)
    }

    @Test
    fun `중복 판정 키는 캐시 쿼리를 뺀다`() {
        assertEquals(
            registry.dedupeKey("https://example.com/comic/1/001.jpg?v=2&t=99"),
            registry.dedupeKey("https://example.com/comic/1/001.jpg")
        )
        assertTrue(
            registry.dedupeKey("https://example.com/comic/1/001.jpg?page=2") !=
                registry.dedupeKey("https://example.com/comic/1/001.jpg")
        )
    }

    @Test
    fun `주소에 스킴이 없으면 https를 붙인다`() {
        assertEquals("https://example.com/comic/1", registry.resolve("example.com/comic/1"))
    }
}
