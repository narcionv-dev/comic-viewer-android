package com.kkabi.comicviewer.core.source

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 이미지 URL 탐색 검증(다운로드 엔진 리팩터링 테스트 6·7·8·9).
 *
 * - placeholder 제거
 * - `srcset` 해석·전략(FIRST/HIGHEST/CAPPED)
 * - 지연 로딩 속성 우선순위
 * - 페이지가 정한 랜덤 `data-*` 속성
 * - `display:none` 소스별 옵션
 */
class ImageUrlDiscoveryTest {

    private val base = "https://example.com/comic/1"
    private val discoverer = ImageUrlDiscoverer()

    // ---------------------------------------------------------------- placeholder

    @Test
    fun `placeholder는 제외하고 실제 이미지만 남긴다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif">
              <img src="/img/lazy_loading.gif">
              <img src="/img/transparent.gif">
              <img src="/img/1x1.png">
              <img src="data:image/gif;base64,R0lGODlhAQABAAAAACw=">
              <img src="/comic/1/001.jpg">
              <img src="/comic/1/002.jpg">
            </body></html>
        """.trimIndent()

        val result = discoverer.discover(html, base, "generic")

        assertEquals(
            listOf("$base/001.jpg", "$base/002.jpg"),
            result.images.map { it.url }
        )
        assertTrue(result.images.all { !ComicUrls.isPlaceholder(it.url) })
    }

    @Test
    fun `의미 없는 placeholder 값이면 다음 속성을 본다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif" data-src="/img/blank.gif" data-original="/img/001.jpg">
            </body></html>
        """.trimIndent()

        val result = discoverer.discover(html, base, "generic")

        assertEquals(listOf("https://example.com/img/001.jpg"), result.images.map { it.url })
    }

    // ---------------------------------------------------------------- 지연 로딩 우선순위

    @Test
    fun `지연 로딩 속성은 정해진 우선순위로 고른다`() {
        val html = """
            <html><body>
              <img data-pagespeed-lazy-src="/comic/1/a.jpg" data-src="/comic/1/b.jpg" src="/comic/1/z.jpg">
              <img data-src="/comic/1/c.jpg" data-original="/comic/1/d.jpg" src="/comic/1/z2.jpg">
              <img data-original="/comic/1/e.jpg" data-lazy-src="/comic/1/f.jpg" src="/comic/1/z3.jpg">
              <img data-lazy-src="/comic/1/g.jpg" src="/comic/1/z4.jpg">
              <img data-aload="/comic/1/h.jpg" data-original="/comic/1/i.jpg">
              <img src="/comic/1/only-src.jpg">
            </body></html>
        """.trimIndent()

        val urls = discoverer.discover(html, base, "generic").images.map { it.url }

        assertEquals(
            listOf(
                "$base/a.jpg",
                "$base/c.jpg",
                "$base/e.jpg",
                "$base/g.jpg",
                "$base/h.jpg",
                "$base/only-src.jpg"
            ),
            urls
        )
    }

    @Test
    fun `data-srcset은 data-aload와 data-original보다 앞선다`() {
        val html = """
            <html><body>
              <img data-srcset="/comic/1/set-small.jpg 1x, /comic/1/set-large.jpg 2x"
                   data-aload="/comic/1/aload.jpg" data-original="/comic/1/original.jpg">
            </body></html>
        """.trimIndent()

        val urls = discoverer.discover(html, base, "generic").images.map { it.url }

        assertEquals(listOf("$base/set-small.jpg"), urls)
    }

    // ---------------------------------------------------------------- srcset

    @Test
    fun `srcset 후보를 파싱하고 문자열 전체를 주소로 쓰지 않는다`() {
        val candidates = SrcsetParser.parse("/a.jpg 400w, /b.jpg 800w, /c.jpg 1200w")
        assertEquals(3, candidates.size)
        assertEquals(400, candidates[0].width)
        assertEquals("/b.jpg", candidates[1].url)
        assertEquals(1200, candidates[2].width)

        val densities = SrcsetParser.parse("/a.jpg 1x, /b.jpg 2x, /c.jpg 3x")
        assertEquals(2.0, densities[1].density!!, 0.0001)
    }

    @Test
    fun `srcset 전략을 바꿔 고를 수 있다`() {
        val srcset = "/a.jpg 400w, /b.jpg 800w, /c.jpg 1600w"

        assertEquals("/a.jpg", SrcsetParser.pick(srcset, SrcsetStrategy.FIRST))
        assertEquals("/c.jpg", SrcsetParser.pick(srcset, SrcsetStrategy.HIGHEST))
        // 상한(1200) 이하 중 가장 큰 것 — 무조건 가장 큰 이미지를 받지 않는다.
        assertEquals("/b.jpg", SrcsetParser.pick(srcset, SrcsetStrategy.CAPPED, maxWidth = 1200))

        val densitySrcset = "/small.jpg 1x, /large.jpg 2x, /huge.jpg 3x"
        assertEquals("/large.jpg", SrcsetParser.pick(densitySrcset, SrcsetStrategy.CAPPED))
    }

    @Test
    fun `srcset 소스 옵션을 바꾸면 Generic 소스가 그 전략을 쓴다`() {
        val html = """<html><body><img srcset="/img/small.jpg 1x, /img/large.jpg 2x"></body></html>"""

        val first = GenericComicSiteSource().extractPages(html, base)
        assertEquals(listOf("https://example.com/img/small.jpg"), first.images.map { it.url })

        val highest = object : GenericComicSiteSource() {
            override val discoveryOptions: ImageDiscoveryOptions
                get() = ImageDiscoveryOptions(srcsetStrategy = SrcsetStrategy.HIGHEST)
        }
        assertEquals(listOf("https://example.com/img/large.jpg"), highest.extractPages(html, base).images.map { it.url })
    }

    // ---------------------------------------------------------------- 랜덤 data-*

    @Test
    fun `페이지 설정에서 랜덤 data 속성 키를 찾아 쓴다`() {
        val html = """
            <html><head><script>var data_attribute = 'k9x2';</script></head>
            <body>
              <img src="/img/blank.gif" data-other="/comic/1/wrong.jpg" data-k9x2="/comic/1/001.jpg">
              <img src="/img/blank.gif" data-k9x2="/comic/1/002.jpg">
            </body></html>
        """.trimIndent()

        assertEquals("k9x2", discoverer.dynamicAttributeKey(html))

        val urls = discoverer.discover(html, base, "manatoki").images.map { it.url }
        // 키를 아는 속성(data-k9x2)을 먼저 쓰고, 다른 data-* 는 키가 없을 때만 본다.
        assertEquals(listOf("$base/001.jpg", "$base/002.jpg"), urls)
    }

    @Test
    fun `고정 속성명을 모르면 값이 이미지 주소처럼 생긴 data-*를 찾는다`() {
        val html = """
            <html><body>
              <img src="/img/blank.gif" data-rnd77="/comic/1/001.jpg">
              <img src="/img/blank.gif" data-rnd77="/comic/1/002.jpg">
            </body></html>
        """.trimIndent()

        val urls = discoverer.discover(html, base, "generic").images.map { it.url }

        assertEquals(listOf("$base/001.jpg", "$base/002.jpg"), urls)
    }

    @Test
    fun `data 속성 키 패턴이 없으면 null이다`() {
        assertNull(discoverer.dynamicAttributeKey("<html><body><img src='/a.jpg'></body></html>"))
    }

    // ---------------------------------------------------------------- display:none 옵션

    @Test
    fun `display none 은 기본으로 빼고 소스 옵션으로 포함할 수 있다`() {
        val html = """
            <html><body>
              <div style="display:none"><img src="/comic/1/hidden.jpg"></div>
              <img src="/comic/1/visible.jpg">
            </body></html>
        """.trimIndent()

        assertEquals(
            listOf("$base/visible.jpg"),
            discoverer.discover(html, base, "generic").images.map { it.url }
        )

        val includingHidden = ImageUrlDiscoverer(ImageDiscoveryOptions(excludeHidden = false))
        assertEquals(
            listOf("$base/hidden.jpg", "$base/visible.jpg"),
            includingHidden.discover(html, base, "generic").images.map { it.url }
        )
    }

    @Test
    fun `상대 주소는 절대 주소로 바꾸고 중복은 한 번만 담는다`() {
        val html = """
            <html><body>
              <img src="/comic/1/001.jpg?v=1">
              <img src="/comic/1/001.jpg?v=2">
              <img src="https://example.com/comic/1/002.jpg">
            </body></html>
        """.trimIndent()

        val urls = discoverer.discover(html, base, "generic").images.map { it.url }

        assertEquals(listOf("$base/001.jpg?v=1", "$base/002.jpg"), urls)
    }
}
