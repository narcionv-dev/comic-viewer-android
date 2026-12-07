package com.kkabi.comicviewer.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 소형 이미지·아이콘 필터 검증. 추출기와 같은 규칙인지, 그리고 110px 기준이 맞는지 본다.
 */
class ImageFilterTest {

    @Test
    fun `아이콘 로고 배너 광고 픽셀 주소는 걸러진다`() {
        assertTrue(ImageFilter.isSkippedUrl("https://example.com/static/logo.png"))
        assertTrue(ImageFilter.isSkippedUrl("https://example.com/img/spinner.gif"))
        assertTrue(ImageFilter.isSkippedUrl("https://ads.doubleclick.net/pixel.gif"))
        assertTrue(ImageFilter.isSkippedUrl("https://example.com/icon.svg"))
        assertTrue(ImageFilter.isSkippedUrl("https://example.com/img/1x1.png"))
        assertTrue(ImageFilter.isSkippedUrl(""))

        assertFalse(ImageFilter.isSkippedUrl("https://example.com/comic/12/001.jpg"))
        assertFalse(ImageFilter.isSkippedUrl("https://cdn.example.com/toon/5/012.webp"))
    }

    @Test
    fun `파일 이름만 보면 쿼리에 logo가 들어간 멀쩡한 이미지는 살린다`() {
        val url = "https://cdn.example.com/comic/5/003.jpg?from=logo&w=800"

        // 추출기와 같은 주소 전체 기준으로는 걸리지만,
        assertTrue(ImageFilter.isSkippedUrl(url))
        // 파일 이름(003.jpg)만 보면 만화 이미지다.
        assertFalse(ImageFilter.isSkippedFileName(url))

        assertEquals("003.jpg", ImageFilter.fileName(url))
        assertEquals("jpg", ImageFilter.extension(url))
        assertEquals("003.jpg", ImageFilter.fileName("https://cdn.example.com/comic/5/003.jpg#page"))
        assertEquals("", ImageFilter.fileName(null))

        // 파일 이름에 배너·로고가 있으면 파일 이름 기준으로도 걸린다.
        assertTrue(ImageFilter.isSkippedFileName("https://cdn.example.com/a/banner_top.png"))
        assertTrue(ImageFilter.isSkippedFileName("https://cdn.example.com/a/BANNER.png"))
        assertEquals("png", ImageFilter.extension("https://cdn.example.com/a/banner_top.png?v=2"))
    }

    @Test
    fun `한 변이라도 110px보다 작으면 작은 이미지로 본다`() {
        assertTrue(ImageFilter.isTooSmall(100, 900))
        assertTrue(ImageFilter.isTooSmall(900, 109))
        assertFalse(ImageFilter.isTooSmall(110, 110))
        assertFalse(ImageFilter.isTooSmall(720, 1280))
        assertTrue(ImageFilter.isTooSmall(0, 0))

        // 크기를 아직 모르면(null) 숨기지 않는다.
        assertFalse(ImageFilter.isTooSmall(null as ImageSize?))
        assertTrue(ImageFilter.isTooSmall(ImageSize(60, 60)))
        assertFalse(ImageFilter.isTooSmall(ImageSize(600, 800)))

        // 기준을 바꿔 쓸 수도 있다.
        assertFalse(ImageFilter.isTooSmall(100, 900, minSize = 80))
    }

    @Test
    fun `주소와 크기 조건을 따로 켜고 끌 수 있다`() {
        val iconUrl = "https://example.com/logo.png"

        assertFalse(ImageFilter.isVisible(iconUrl))
        assertTrue(ImageFilter.isVisible(iconUrl, checkUrl = false))
        assertFalse(ImageFilter.isVisible(iconUrl, size = ImageSize(1000, 1000)))
        assertTrue(ImageFilter.isVisible(iconUrl, size = ImageSize(1000, 1000), checkUrl = false))
        assertTrue(
            ImageFilter.isVisible(
                "https://example.com/comic/1.jpg",
                size = ImageSize(60, 60),
                checkSize = false
            )
        )
        assertFalse(
            ImageFilter.isVisible("https://example.com/comic/1.jpg", size = ImageSize(60, 60))
        )
    }

    @Test
    fun `목록에서 아이콘과 작은 이미지를 걸러 내고 순서는 그대로 둔다`() {
        val images = listOf(
            ComicImage("https://example.com/comic/1.jpg", "https://example.com/1"),
            ComicImage("https://example.com/logo.png", "https://example.com/1"),
            ComicImage("https://example.com/comic/2.jpg", "https://example.com/1"),
            ComicImage("https://example.com/comic/3.jpg", "https://example.com/1")
        )
        // 3.jpg는 아직 크기를 모른다 → 그대로 둔다. 2.jpg는 60x60 → 숨긴다.
        val sizes = listOf(
            ImageSize(800, 1200),
            ImageSize(800, 1200),
            ImageSize(60, 60)
        )

        assertEquals(listOf(images[0], images[3]), ImageFilter.filterImages(images, sizes))
        assertEquals(images, ImageFilter.filterImages(images, sizes, checkSize = false, checkUrl = false))
    }

    @Test
    fun `주소 목록은 중복을 지우고 아이콘을 뺀다`() {
        val urls = listOf(
            "https://example.com/comic/1.jpg",
            "https://example.com/logo.png",
            "https://example.com/comic/1.jpg",
            "https://example.com/comic/2.jpg"
        )

        assertEquals(
            listOf("https://example.com/comic/1.jpg", "https://example.com/comic/2.jpg"),
            ImageFilter.filterUrls(urls)
        )
    }
}
