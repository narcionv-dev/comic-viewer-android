package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.source.BrowserRequirement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 응답 검증(매직바이트·최소 크기·HTML 판별) 단위 테스트.
 *
 * 네트워크 없이 바이트 배열만으로 돌아간다.
 */
class ImageValidationTest {

    private fun jpeg(size: Int = 200): ByteArray {
        val bytes = ByteArray(size)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xD8.toByte()
        bytes[2] = 0xFF.toByte()
        bytes[3] = 0xE0.toByte()
        return bytes
    }

    private fun png(size: Int = 200): ByteArray {
        val bytes = ByteArray(size)
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyInto(bytes)
        return bytes
    }

    private fun ascii(text: String, pad: Int = 200): ByteArray {
        val bytes = ByteArray(maxOf(pad, text.length))
        text.toByteArray().copyInto(bytes)
        return bytes
    }

    @Test
    fun `매직바이트로 형식을 알아낸다`() {
        assertEquals(ImageMime.JPEG, ImageValidation.sniff(jpeg()))
        assertEquals(ImageMime.PNG, ImageValidation.sniff(png()))
        assertEquals(ImageMime.GIF, ImageValidation.sniff(ascii("GIF89a", 16)))
        assertEquals(ImageMime.BMP, ImageValidation.sniff(byteArrayOf(0x42, 0x4D, 0, 0, 0, 0)))

        val webp = ByteArray(16)
        "RIFF".toByteArray().copyInto(webp)
        "WEBP".toByteArray().copyInto(webp, 8)
        assertEquals(ImageMime.WEBP, ImageValidation.sniff(webp))

        val avif = ByteArray(16)
        "ftypavif".toByteArray().copyInto(avif, 4)
        assertEquals(ImageMime.AVIF, ImageValidation.sniff(avif))

        val heic = ByteArray(16)
        "ftypheic".toByteArray().copyInto(heic, 4)
        assertEquals(ImageMime.HEIC, ImageValidation.sniff(heic))
    }

    @Test
    fun `모르는 바이트는 UNKNOWN이다`() {
        assertEquals(ImageMime.UNKNOWN, ImageValidation.sniff(ascii("hello world")))
        assertEquals(ImageMime.UNKNOWN, ImageValidation.sniff(ByteArray(0)))
    }

    @Test
    fun `정상 JPEG는 받아 준다`() {
        val verdict = ImageValidation.inspect(jpeg(200), 200, "image/jpeg")
        assertTrue("받아 줘야 해요: $verdict", verdict is ImageValidation.Verdict.Accepted)
        assertEquals(ImageMime.JPEG, (verdict as ImageValidation.Verdict.Accepted).mime)
    }

    @Test
    fun `128바이트 미만은 오류 페이지로 본다`() {
        val verdict = ImageValidation.inspect(jpeg(100), 100, "image/jpeg")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.TOO_SMALL, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `HTML이 오면 거절한다`() {
        listOf(
            "<html><body>blocked</body></html>",
            "<!DOCTYPE html><html></html>",
            "  \n<html></html>",
            "<?xml version=\"1.0\"?><html></html>",
            "<head><title>err</title></head>"
        ).forEach { html ->
            val verdict = ImageValidation.inspect(ascii(html), 200, null)
            assertTrue("HTML을 거절해야 해요: $html → $verdict", verdict is ImageValidation.Verdict.Rejected)
            assertEquals(DownloadFailureReason.HTML_PAGE, (verdict as ImageValidation.Verdict.Rejected).reason)
        }
    }

    @Test
    fun `BOM이 붙은 HTML도 거절한다`() {
        val bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte())
        val html = "<html><body>x</body></html>".toByteArray()
        val bytes = ByteArray(bom.size + html.size + 100)
        bom.copyInto(bytes)
        html.copyInto(bytes, bom.size)

        val verdict = ImageValidation.inspect(bytes, bytes.size.toLong(), "text/html; charset=utf-8")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.HTML_PAGE, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `SVG는 만화 이미지로 받지 않는다`() {
        val verdict = ImageValidation.inspect(ascii("<svg><rect/></svg>"), 200, "image/svg+xml")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.NOT_IMAGE, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `이미지라고 했는데 모르는 형식이면 서버 말을 믿는다`() {
        val verdict = ImageValidation.inspect(ascii("weird-binary", 200), 200, "image/jxl")
        assertTrue(verdict is ImageValidation.Verdict.Accepted)
        assertEquals(ImageMime.UNKNOWN, (verdict as ImageValidation.Verdict.Accepted).mime)
    }

    @Test
    fun `형식도 모르고 서버도 이미지라고 하지 않으면 거절한다`() {
        val verdict = ImageValidation.inspect(ascii("just text", 300), 300, "text/plain")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.NOT_IMAGE, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `Content-Type이 text HTML이면 본문과 무관하게 거절한다`() {
        val verdict = ImageValidation.inspect(jpeg(200), 200, "text/html")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.HTML_PAGE, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `빈 본문은 EMPTY_BODY로 거절한다`() {
        val verdict = ImageValidation.inspect(ByteArray(0), 0, "image/jpeg")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.EMPTY_BODY, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `상한을 넘는 이미지는 거절한다`() {
        val verdict = ImageValidation.inspect(jpeg(), ImageValidation.MAX_BYTES + 1, "image/jpeg")
        assertTrue(verdict is ImageValidation.Verdict.Rejected)
        assertEquals(DownloadFailureReason.TOO_LARGE, (verdict as ImageValidation.Verdict.Rejected).reason)
    }

    @Test
    fun `차단 표식을 찾는다`() {
        val html = ascii("<html><title>Just a moment...</title><div id=cf-challenge></div></html>")
        assertNotNull(ImageValidation.findChallengeMarker(html, BrowserRequirement.DEFAULT_CHALLENGE_MARKERS))

        val image = jpeg()
        assertNull(ImageValidation.findChallengeMarker(image, BrowserRequirement.DEFAULT_CHALLENGE_MARKERS))
    }
}
