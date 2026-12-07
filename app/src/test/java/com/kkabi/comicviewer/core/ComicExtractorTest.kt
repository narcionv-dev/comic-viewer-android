package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 코어 추출 로직 검증. 네트워크 없이 HTML 문자열만으로 돌아간다.
 * `gradle testDebugUnitTest`로 실행된다(CI에서 APK 빌드 전에 돈다).
 */
class ComicExtractorTest {

    @Test
    fun `일반 이미지 태그는 지연 로딩 속성을 먼저 쓰고 로고는 건너뛴다`() {
        val html = """
            <html><head><title> 1화 - 테스트 만화 </title></head>
            <body>
              <img src="/static/logo.png">
              <img src="/thumb/1.jpg" data-src="/comic/1/001.jpg">
              <img data-original="https://cdn.example.com/comic/1/002.jpg">
              <img src="/comic/1/001.jpg">
            </body></html>
        """.trimIndent()

        val page = ComicExtractor.parsePage(html, "https://example.com/comic/1")

        assertEquals("1화 - 테스트 만화", page.title)
        assertEquals(
            listOf(
                "https://example.com/comic/1/001.jpg",
                "https://cdn.example.com/comic/1/002.jpg"
            ),
            page.images
        )
    }

    @Test
    fun `이전화 다음화 링크를 한글 문구로 찾는다`() {
        val html = """
            <html><head><title>2화</title></head>
            <body>
              <a href="/comic/1">이전화</a>
              <a href="/comic/3">다음화</a>
              <img src="/img/01.jpg">
            </body></html>
        """.trimIndent()

        val page = ComicExtractor.parsePage(html, "https://example.com/comic/2")

        assertEquals("https://example.com/comic/1", page.prevUrl)
        assertEquals("https://example.com/comic/3", page.nextUrl)
    }

    @Test
    fun `스크립트에 이미지 목록을 심은 뷰어도 읽는다`() {
        val html = """
            <html><head><title>페이지</title></head>
            <body>
              <script>
                const urls = "001.jpg,002.jpg,003.jpg";
                const toonTitle = "테스트 5화";
                const folder = "f1";
                const folder2 = "";
                const parentId = "999";
                const id = "555";
              </script>
            </body></html>
        """.trimIndent()

        val page = ComicExtractor.parsePage(html, "https://toon.example.com/detail/999/555")

        assertEquals("테스트 5화", page.title)
        assertEquals(3, page.images.size)
        assertEquals("https://www.11angle.net/image_pst-123/f1/999/001.jpg", page.images.first())
        assertTrue(page.images.last().endsWith("/f1/999/003.jpg"))
    }

    @Test
    fun `이미지가 없으면 og image로 대신한다`() {
        val html = """
            <html><head>
              <title>광고 페이지</title>
              <meta property="og:image" content="/share/cover.jpg">
            </head><body><div>이미지는 스크립트로 그려짐</div></body></html>
        """.trimIndent()

        val page = ComicExtractor.parsePage(html, "https://example.com/view/1")

        assertEquals(listOf("https://example.com/share/cover.jpg"), page.images)
        assertNull(page.prevUrl)
        assertNull(page.nextUrl)
    }

    @Test
    fun `주소에 스킴이 없으면 https를 붙이고 잘못된 주소는 거절한다`() {
        assertEquals("https://example.com/a", ComicExtractor.normalizeUrl("example.com/a"))
        assertEquals("http://example.com/a", ComicExtractor.normalizeUrl("http://example.com/a"))
        assertTrue(
            runCatching { ComicExtractor.normalizeUrl("   ") }
                .exceptionOrNull() is ComicExtractException
        )
    }
}
