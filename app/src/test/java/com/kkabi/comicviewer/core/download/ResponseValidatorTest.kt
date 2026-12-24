package com.kkabi.comicviewer.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 응답 검증(10. HTML 응답 거부 · 11. 잘못된 매직바이트 거부)과 설정 가능한 최소 크기·Content-Length 검증.
 */
class ResponseValidatorTest {

    private val validator = ResponseValidator()

    private fun jpeg(size: Int = 256): ByteArray {
        val bytes = ByteArray(size)
        bytes[0] = 0xFF.toByte()
        bytes[1] = 0xD8.toByte()
        bytes[2] = 0xFF.toByte()
        bytes[3] = 0xE0.toByte()
        return bytes
    }

    private fun png(size: Int = 256): ByteArray {
        val bytes = ByteArray(size)
        byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A).copyInto(bytes)
        return bytes
    }

    // ---------------------------------------------------------------- 10. HTML 응답 거부

    @Test
    fun `HTML Content-Type은 이미지로 받지 않는다`() {
        val html = "<html><head><title>오류</title></head><body>없음</body></html>".toByteArray()
        val verdict = validator.validateHead(200, "text/html; charset=utf-8", null, null, html)
        assertTrue(verdict is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.HTML_PAGE, (verdict as ResponseVerdict.Reject).reason)
    }

    @Test
    fun `Content-Type이 octet-stream이어도 본문이 HTML이면 거부한다`() {
        val html = "\n<!DOCTYPE html><html><body>Access denied</body></html>".toByteArray()
        val verdict = validator.validateHead(200, "application/octet-stream", null, null, html)
        assertTrue(verdict is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.HTML_PAGE, (verdict as ResponseVerdict.Reject).reason)
    }

    @Test
    fun `Cloudflare 차단 페이지는 재시도하지 않고 NeedsBrowser다`() {
        val html = "<html><head><title>Just a moment...</title></head><body>cf-challenge checking your browser</body></html>".toByteArray()
        val verdict = validator.validateHead(403, "text/html", null, "cloudflare", html)
        assertTrue(verdict is ResponseVerdict.NeedsBrowser)
        assertEquals("cloudflare", (verdict as ResponseVerdict.NeedsBrowser).reason)
    }

    @Test
    fun `캡차 페이지도 NeedsBrowser로 판정한다`() {
        val html = "<html><body><form id=\"fcaptcha\">captcha</form></body></html>".toByteArray()
        val verdict = validator.validateHead(200, "text/html", null, null, html)
        assertTrue(verdict is ResponseVerdict.NeedsBrowser)
        assertEquals("captcha", (verdict as ResponseVerdict.NeedsBrowser).reason)
    }

    @Test
    fun `로그인 안내 페이지와 401은 LOGIN_REQUIRED로 옮길 수 있는 NeedsBrowser다`() {
        val loginHtml = "<html><body>로그인이 필요해요. 로그인 후 이용해 주세요.</body></html>".toByteArray()
        val loginPage = validator.validateHead(200, "text/html", null, null, loginHtml)
        assertTrue(loginPage is ResponseVerdict.NeedsBrowser)
        assertEquals("login_required", (loginPage as ResponseVerdict.NeedsBrowser).reason)

        val unauthorized = validator.validateHead(401, "text/plain", null, null, "no".toByteArray())
        assertTrue(unauthorized is ResponseVerdict.NeedsBrowser)
        assertEquals("login_required", (unauthorized as ResponseVerdict.NeedsBrowser).reason)
    }

    // ---------------------------------------------------------------- 11. 매직바이트

    @Test
    fun `JPEG PNG WEBP AVIF 매직바이트를 알아본다`() {
        assertTrue(validator.validateHead(200, "image/jpeg", 256, null, jpeg()) is ResponseVerdict.Accept)
        val pngVerdict = validator.validateHead(200, "image/png", 256, null, png()) as ResponseVerdict.Accept
        assertEquals(ImageMime.PNG, pngVerdict.mime)

        val webpHead = ByteArray(64).also {
            "RIFF".toByteArray().copyInto(it, 0)
            "WEBP".toByteArray().copyInto(it, 8)
        }
        assertEquals(ImageMime.WEBP, (validator.validateHead(200, "image/webp", null, null, webpHead) as ResponseVerdict.Accept).mime)

        val avifHead = ByteArray(64).also {
            "ftypavif".toByteArray().copyInto(it, 4)
        }
        assertEquals(ImageMime.AVIF, (validator.validateHead(200, "image/avif", null, null, avifHead) as ResponseVerdict.Accept).mime)
    }

    @Test
    fun `매직바이트가 이미지가 아니면 거절한다`() {
        val notImage = "this is definitely not an image ".repeat(10).toByteArray()
        val verdict = validator.validateHead(200, "application/octet-stream", null, null, notImage)
        assertTrue(verdict is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.NOT_IMAGE, (verdict as ResponseVerdict.Reject).reason)
    }

    @Test
    fun `이미지가 아닌 Content-Type은 거절한다`() {
        val verdict = validator.validateHead(200, "application/json", null, null, jpeg())
        assertTrue(verdict is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.NOT_IMAGE, (verdict as ResponseVerdict.Reject).reason)
    }

    @Test
    fun `최소 본문 크기는 설정으로 바꿀 수 있다`() {
        assertEquals(
            DownloadFailureReason.TOO_SMALL,
            (validator.validateComplete(jpeg(100), 100, "image/jpeg") as ResponseVerdict.Reject).reason
        )

        val strict = ResponseValidator(ResponseValidationConfig(minBodySize = 1_000))
        val verdict = strict.validateComplete(jpeg(256), 256, "image/jpeg")
        assertTrue(verdict is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.TOO_SMALL, (verdict as ResponseVerdict.Reject).reason)

        // 256B 이미지를 정상 콘텐츠로 받는 사이트 설정(최소 100B).
        val lenient = ResponseValidator(ResponseValidationConfig(minBodySize = 100))
        assertTrue(lenient.validateComplete(jpeg(256), 256, "image/jpeg") is ResponseVerdict.Accept)
    }

    @Test
    fun `Content-Length가 상한을 넘으면 거절하고 받은 길이가 다르면 다시 시도한다`() {
        val config = ResponseValidationConfig(maxBodySize = 1_000)
        val strict = ResponseValidator(config)
        val tooLarge = strict.validateHead(200, "image/jpeg", 5_000, null, jpeg())
        assertTrue(tooLarge is ResponseVerdict.Reject)
        assertEquals(DownloadFailureReason.TOO_LARGE, (tooLarge as ResponseVerdict.Reject).reason)

        val mismatch = validator.validateComplete(jpeg(), actualLength = 100, contentType = "image/jpeg", declaredLength = 256)
        assertTrue(mismatch is ResponseVerdict.Retryable)
        assertEquals(DownloadFailureReason.IO, (mismatch as ResponseVerdict.Retryable).reason)
    }

    // ---------------------------------------------------------------- 상태 코드

    @Test
    fun `상태 코드별로 재시도·거절을 나눈다`() {
        val rateLimited = validator.validateHead(429, "text/plain", null, null, "slow down".toByteArray())
        assertTrue(rateLimited is ResponseVerdict.Retryable)
        assertEquals(DownloadFailureReason.RATE_LIMITED, (rateLimited as ResponseVerdict.Retryable).reason)

        val serverError = validator.validateHead(503, "text/plain", null, null, "busy".toByteArray())
        assertTrue(serverError is ResponseVerdict.Retryable)
        assertEquals(DownloadFailureReason.SERVER_ERROR, (serverError as ResponseVerdict.Retryable).reason)

        assertEquals(
            DownloadFailureReason.NOT_FOUND,
            (validator.validateHead(404, "text/plain", null, null, "no".toByteArray()) as ResponseVerdict.Reject).reason
        )
        assertEquals(
            DownloadFailureReason.FORBIDDEN,
            (validator.validateHead(403, "text/plain", null, null, "no".toByteArray()) as ResponseVerdict.Reject).reason
        )
        assertEquals(
            DownloadFailureReason.BAD_REQUEST,
            (validator.validateHead(400, "text/plain", null, null, "bad".toByteArray()) as ResponseVerdict.Reject).reason
        )
    }
}
