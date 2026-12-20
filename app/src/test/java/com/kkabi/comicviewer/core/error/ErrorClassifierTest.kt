package com.kkabi.comicviewer.core.error

import com.kkabi.comicviewer.core.download.DownloadFailureReason
import com.kkabi.comicviewer.core.download.DownloadResult
import com.kkabi.comicviewer.core.download.ImageMime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.MalformedURLException
import java.net.NoRouteToHostException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.time.Instant
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLHandshakeException

/** P0-2 — [ErrorClassifier]의 분류·재시도 여부·대기 시간·가려진 요약 검증. */
class ErrorClassifierTest {

    private val fastPolicy = RetryPolicy(
        maxAttempts = 3,
        stepsMillis = listOf(300L, 800L),
        jitterRatio = 0.0
    )

    private val url = "https://example.com/comic/1"

    // ---------------------------------------------------------------- HTTP 상태

    @Test
    fun `HTTP 429는 요청 제한이고 Retry-After를 권장 대기로 쓴다`() {
        val error = ErrorClassifier.classifyHttp(
            statusCode = 429,
            url = url,
            retryAfterMillis = 5_000L,
            retryPolicy = fastPolicy
        )

        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, error.category)
        assertTrue(error.retryable)
        assertEquals(5_000L, error.suggestedWaitMs)
        assertEquals(429, error.httpStatus)
        assertEquals("HTTP_429", error.causeCode)
        assertEquals(ViewerErrorScope.SITE_CONNECTION, error.scope)
        assertEquals("example.com", error.host)
        assertTrue(error.isBlocked)
        assertFalse(error.suggestsBrowser)
    }

    @Test
    fun `HTTP 429에 Retry-After가 없으면 지수 백오프를 권장한다`() {
        val error = ErrorClassifier.classifyHttp(429, url = url, retryPolicy = fastPolicy)

        assertTrue(error.retryable)
        assertEquals(300L, error.suggestedWaitMs)
        assertEquals(429, error.httpStatus)
    }

    @Test
    fun `HTTP 403은 차단이고 재시도하지 않으며 브라우저를 권한다`() {
        val error = ErrorClassifier.classifyHttp(403, url = url, bodyHint = "Forbidden", retryPolicy = fastPolicy)

        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, error.category)
        assertFalse(error.retryable)
        assertNull(error.suggestedWaitMs)
        assertEquals(403, error.httpStatus)
        assertEquals("HTTP_403", error.causeCode)
        assertTrue(error.isBlocked)
        assertTrue("403은 브라우저로 열어 볼 수 있다", error.suggestsBrowser)
    }

    @Test
    fun `HTTP 403에 Cloudflare 표식이 있으면 CLOUDFLARE로 분류한다`() {
        val byBody = ErrorClassifier.classifyHttp(
            403,
            url = url,
            bodyHint = "<title>Just a moment...</title><div id=\"cf-challenge-running\"></div>",
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, byBody.category)
        assertEquals("CLOUDFLARE", byBody.causeCode)
        assertTrue(byBody.suggestsBrowser)

        val byHeader = ErrorClassifier.classifyHttp(
            403,
            url = url,
            bodyHint = "<html><body>blocked</body></html>",
            isCloudflare = true,
            retryPolicy = fastPolicy
        )
        assertEquals("CLOUDFLARE", byHeader.causeCode)
    }

    @Test
    fun `HTTP 403에 캡차나 로그인 문구가 있으면 AUTH_OR_CAPTCHA로 나눈다`() {
        val captcha = ErrorClassifier.classifyHttp(
            403,
            url = url,
            bodyHint = "<html><body>Please solve the CAPTCHA to continue</body></html>",
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, captcha.category)
        assertEquals("CAPTCHA", captcha.causeCode)
        assertFalse(captcha.retryable)
        assertTrue(captcha.suggestsBrowser)

        val login = ErrorClassifier.classifyHttp(
            403,
            url = url,
            bodyHint = "<p>로그인이 필요합니다.</p>",
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, login.category)
        assertEquals("LOGIN_REQUIRED", login.causeCode)
    }

    @Test
    fun `HTTP 401은 로그인 필요로 분류하고 재시도하지 않는다`() {
        val error = ErrorClassifier.classifyHttp(401, url = url, retryPolicy = fastPolicy)

        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, error.category)
        assertFalse(error.retryable)
        assertNull(error.suggestedWaitMs)
        assertEquals(401, error.httpStatus)
        assertEquals("HTTP_401", error.causeCode)
        assertTrue(error.suggestsBrowser)
    }

    @Test
    fun `HTTP 404와 410은 NOT_FOUND로 분류한다`() {
        val notFound = ErrorClassifier.classifyHttp(404, url = url, retryPolicy = fastPolicy)
        assertEquals(ViewerErrorCategory.NOT_FOUND, notFound.category)
        assertFalse(notFound.retryable)
        assertEquals("HTTP_404", notFound.causeCode)
        assertFalse(notFound.suggestsBrowser)

        val gone = ErrorClassifier.classifyHttp(410, url = url, retryPolicy = fastPolicy)
        assertEquals(ViewerErrorCategory.NOT_FOUND, gone.category)
        assertEquals("HTTP_410", gone.causeCode)
    }

    @Test
    fun `HTTP 5xx는 SERVER_ERROR이고 일시 오류만 재시도한다`() {
        for (code in listOf(500, 502, 503, 504, 520, 599)) {
            val error = ErrorClassifier.classifyHttp(code, url = url, retryPolicy = fastPolicy)
            assertEquals("HTTP $code", ViewerErrorCategory.SERVER_ERROR, error.category)
            assertTrue("HTTP $code 는 재시도 가능해야 해요", error.retryable)
            assertEquals(300L, error.suggestedWaitMs)
            assertEquals("HTTP_$code", error.causeCode)
            assertEquals(code, error.httpStatus)
        }

        for (code in listOf(501, 505)) {
            val error = ErrorClassifier.classifyHttp(code, url = url, retryPolicy = fastPolicy)
            assertEquals(ViewerErrorCategory.SERVER_ERROR, error.category)
            assertFalse("HTTP $code 는 재시도하지 않는다", error.retryable)
            assertNull(error.suggestedWaitMs)
        }
    }

    @Test
    fun `HTTP 503 Cloudflare 차단 페이지는 요청 제한 차단으로 분류한다`() {
        val error = ErrorClassifier.classifyHttp(
            503,
            url = url,
            bodyHint = "<html><title>Just a moment...</title><div id=\"challenge-platform\"></div></html>",
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, error.category)
        assertEquals("CLOUDFLARE", error.causeCode)
        assertFalse(error.retryable)
    }

    @Test
    fun `HTTP 408은 TIMEOUT, 451은 차단, 400은 UNSUPPORTED_SITE다`() {
        val timeout = ErrorClassifier.classifyHttp(408, url = url, retryPolicy = fastPolicy)
        assertEquals(ViewerErrorCategory.TIMEOUT, timeout.category)
        assertTrue(timeout.retryable)
        assertEquals("HTTP_408", timeout.causeCode)

        val blocked = ErrorClassifier.classifyHttp(451, url = url, retryPolicy = fastPolicy)
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, blocked.category)
        assertFalse(blocked.retryable)

        val bad = ErrorClassifier.classifyHttp(400, url = url, retryPolicy = fastPolicy)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, bad.category)
        assertFalse(bad.retryable)
        assertEquals("HTTP_400", bad.causeCode)
    }

    // ---------------------------------------------------------------- 예외

    @Test
    fun `SocketTimeoutException은 TIMEOUT으로 분류하고 재시도한다`() {
        val error = ErrorClassifier.classifyThrowable(
            SocketTimeoutException("timeout"),
            url = url,
            retryPolicy = fastPolicy
        )

        assertEquals(ViewerErrorCategory.TIMEOUT, error.category)
        assertTrue(error.retryable)
        assertEquals(300L, error.suggestedWaitMs)
        assertEquals("SOCKET_TIMEOUT", error.causeCode)
        assertNull(error.httpStatus)
        assertEquals(ViewerErrorScope.SITE_CONNECTION, error.scope)
        assertEquals("example.com", error.host)
    }

    @Test
    fun `InterruptedIOException은 메시지에 timeout이 있으면 TIMEOUT이다`() {
        val callTimeout = ErrorClassifier.classifyThrowable(
            InterruptedIOException("timeout"),
            url = url,
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.TIMEOUT, callTimeout.category)
        assertEquals("CALL_TIMEOUT", callTimeout.causeCode)
        assertTrue(callTimeout.retryable)

        val interrupted = ErrorClassifier.classifyThrowable(
            InterruptedIOException(),
            url = url,
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.CONNECTION_FAILED, interrupted.category)
        assertTrue(interrupted.retryable)
    }

    @Test
    fun `DNS 연결 거부 소켓 오류는 CONNECTION_FAILED이고 재시도한다`() {
        val cases = listOf<Pair<IOException, String>>(
            UnknownHostException("example.com") to "DNS",
            ConnectException("Connection refused") to "CONNECT",
            NoRouteToHostException("No route") to "NO_ROUTE",
            SocketException("Connection reset") to "SOCKET",
            IOException("broken pipe") to "IO"
        )

        for ((exception, causeCode) in cases) {
            val error = ErrorClassifier.classifyThrowable(exception, url = url, retryPolicy = fastPolicy)
            assertEquals(exception.toString(), ViewerErrorCategory.CONNECTION_FAILED, error.category)
            assertTrue(exception.toString(), error.retryable)
            assertEquals(exception.toString(), 300L, error.suggestedWaitMs)
            assertEquals(exception.toString(), causeCode, error.causeCode)
            assertEquals("example.com", error.host)
        }
    }

    @Test
    fun `TLS 오류는 연결 실패지만 인증서 문제라 재시도하지 않는다`() {
        val error = ErrorClassifier.classifyThrowable(
            SSLHandshakeException("certificate expired"),
            url = url,
            retryPolicy = fastPolicy
        )

        assertEquals(ViewerErrorCategory.CONNECTION_FAILED, error.category)
        assertFalse(error.retryable)
        assertNull(error.suggestedWaitMs)
        assertEquals("TLS", error.causeCode)
    }

    @Test
    fun `잘못된 주소는 UNSUPPORTED_SITE이고 재시도하지 않는다`() {
        val illegal = ErrorClassifier.classifyThrowable(IllegalArgumentException("bad url"), url = "ftp://example.com")
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, illegal.category)
        assertFalse(illegal.retryable)
        assertEquals("INVALID_URL", illegal.causeCode)

        val malformed = ErrorClassifier.classifyThrowable(MalformedURLException("no protocol"), url = url)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, malformed.category)
        assertEquals("INVALID_URL", malformed.causeCode)
    }

    @Test
    fun `알 수 없는 예외는 UNKNOWN이고 감싼 IOException은 원인을 따라간다`() {
        val unknown = ErrorClassifier.classifyThrowable(IllegalStateException("boom"), url = url)
        assertEquals(ViewerErrorCategory.UNKNOWN, unknown.category)
        assertFalse(unknown.retryable)
        assertEquals("IllegalStateException", unknown.causeCode)

        val wrapped = ErrorClassifier.classifyThrowable(
            RuntimeException("wrap", SocketTimeoutException("timeout")),
            url = url,
            retryPolicy = fastPolicy
        )
        assertEquals(ViewerErrorCategory.TIMEOUT, wrapped.category)
        assertEquals("SOCKET_TIMEOUT", wrapped.causeCode)
    }

    @Test
    fun `이미 분류된 예외(ClassifiedError)는 그 분류를 그대로 돌려준다`() {
        val original = ViewerError(
            category = ViewerErrorCategory.AUTH_OR_CAPTCHA,
            retryable = false,
            suggestedWaitMs = null,
            safeSummary = "캡차 필요",
            causeCode = "CAPTCHA",
            httpStatus = 403,
            scope = ViewerErrorScope.SITE_CONNECTION,
            host = "example.com"
        )
        val classified = object : Exception("classified"), ClassifiedError {
            override val viewerError: ViewerError = original
        }

        assertEquals(original, ErrorClassifier.classifyThrowable(classified, url = url))
    }

    // ---------------------------------------------------------------- HTML·빈 결과

    @Test
    fun `classifyHtml은 캡차·로그인·Cloudflare·빈 결과를 나눈다`() {
        val captcha = ErrorClassifier.classifyHtml(
            "<html><body><div class=\"g-recaptcha\">captcha</div></body></html>",
            url = url
        )
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, captcha.category)
        assertEquals("CAPTCHA", captcha.causeCode)
        assertFalse(captcha.retryable)

        val login = ErrorClassifier.classifyHtml(
            "<html><body>로그인 후 이용해 주세요.</body></html>",
            url = url
        )
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, login.category)
        assertEquals("LOGIN_REQUIRED", login.causeCode)

        val cloudflare = ErrorClassifier.classifyHtml(
            "<html><head><title>Just a moment...</title></head><body>Checking your browser</body></html>",
            url = url
        )
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, cloudflare.category)
        assertEquals("CLOUDFLARE", cloudflare.causeCode)

        val empty = ErrorClassifier.classifyHtml(
            "<html><body><p>그냥 페이지</p></body></html>",
            url = url,
            fallbackCauseCode = "NO_IMAGES"
        )
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, empty.category)
        assertEquals("NO_IMAGES", empty.causeCode)
        assertFalse(empty.retryable)
        assertNull(empty.suggestedWaitMs)
    }

    @Test
    fun `parseOrEmpty와 unsupportedSite는 재시도하지 않는 분류를 만든다`() {
        val empty = ErrorClassifier.parseOrEmpty(url = url, causeCode = "EMPTY_LIST")
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, empty.category)
        assertEquals("EMPTY_LIST", empty.causeCode)
        assertFalse(empty.retryable)
        assertEquals("example.com", empty.host)

        val unsupported = ErrorClassifier.unsupportedSite(url = "https://example.com/x", causeCode = "SCRIPT_ONLY")
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, unsupported.category)
        assertEquals("SCRIPT_ONLY", unsupported.causeCode)
        assertFalse(unsupported.retryable)
    }

    // ---------------------------------------------------------------- Retry-After

    @Test
    fun `parseRetryAfter는 초와 HTTP 날짜를 읽고 0과 상한으로 자른다`() {
        assertEquals(120_000L, ErrorClassifier.parseRetryAfter("120"))
        assertEquals(0L, ErrorClassifier.parseRetryAfter("0"))
        assertEquals(0L, ErrorClassifier.parseRetryAfter("-5"))
        assertEquals(300_000L, ErrorClassifier.parseRetryAfter("999999"))
        assertEquals(5_000L, ErrorClassifier.parseRetryAfter("10", maxMillis = 5_000L))

        val now = Instant.parse("2026-12-21T00:00:00Z")
        val future = DateTimeFormatter.RFC_1123_DATE_TIME.format(now.plusSeconds(30).atOffset(ZoneOffset.UTC))
        assertEquals(30_000L, ErrorClassifier.parseRetryAfter(future, nowMillis = now.toEpochMilli()))
        val past = DateTimeFormatter.RFC_1123_DATE_TIME.format(now.minusSeconds(30).atOffset(ZoneOffset.UTC))
        assertEquals(0L, ErrorClassifier.parseRetryAfter(past, nowMillis = now.toEpochMilli()))

        assertNull(ErrorClassifier.parseRetryAfter(null))
        assertNull(ErrorClassifier.parseRetryAfter("   "))
        assertNull(ErrorClassifier.parseRetryAfter("not-a-date"))
    }

    // ---------------------------------------------------------------- 문자열 메시지

    @Test
    fun `fromMessage는 기존 한국어 메시지에서 원인을 읽는다`() {
        assertEquals(
            ViewerErrorCategory.SERVER_ERROR,
            ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 503)").category
        )
        assertTrue(ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 503)").retryable)
        assertEquals(503, ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 503)").httpStatus)

        assertEquals(
            ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED,
            ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 429)").category
        )
        assertTrue(ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 429)").retryable)

        val forbidden = ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 403)")
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, forbidden.category)
        assertFalse(forbidden.retryable)

        assertEquals(
            ViewerErrorCategory.NOT_FOUND,
            ErrorClassifier.fromMessage("페이지를 열지 못했어요 (HTTP 404)").category
        )
        assertEquals(
            ViewerErrorCategory.UNSUPPORTED_SITE,
            ErrorClassifier.fromMessage("이 사이트는 자동 추출을 지원하지 않아요.").category
        )
        assertEquals(
            ViewerErrorCategory.TIMEOUT,
            ErrorClassifier.fromMessage("사이트에 연결하지 못했어요: timeout").category
        )
        assertEquals(
            ViewerErrorCategory.CONNECTION_FAILED,
            ErrorClassifier.fromMessage("사이트에 연결하지 못했어요.").category
        )
        assertEquals(
            ViewerErrorCategory.PARSE_OR_EMPTY,
            ErrorClassifier.fromMessage("이 페이지에서 소설 본문을 찾지 못했어요.").category
        )
        assertEquals(
            ViewerErrorCategory.UNKNOWN,
            ErrorClassifier.fromMessage("알 수 없는 오류").category
        )
    }

    @Test
    fun `fromMessage는 주소의 민감 정보를 요약에 남기지 않는다`() {
        val error = ErrorClassifier.fromMessage(
            "페이지를 열지 못했어요 (HTTP 403)",
            url = "https://user:pass@example.com/secret-path?token=SECRET"
        )
        assertEquals("example.com", error.host)
        assertFalse(error.safeSummary.contains("SECRET"))
        assertFalse(error.safeSummary.contains("secret-path"))
        assertFalse(error.safeSummary.contains("pass"))
    }

    // ---------------------------------------------------------------- 다운로드 결과

    @Test
    fun `fromDownloadResult는 성공과 취소를 null로 돌려준다`() {
        val success = DownloadResult.Success(
            traceId = "dl-1",
            size = 256,
            mime = ImageMime.JPEG,
            file = null,
            bytes = ByteArray(0),
            attempts = 1,
            contentType = "image/jpeg"
        )
        assertNull(ErrorClassifier.fromDownloadResult(success))
        assertNull(ErrorClassifier.fromDownloadResult(DownloadResult.Cancelled("dl-1")))
    }

    @Test
    fun `fromDownloadResult는 재시도 가능 오류를 이미지 범위로 분류한다`() {
        val rateLimited = ErrorClassifier.fromDownloadResult(
            DownloadResult.RetryableError(
                traceId = "dl-2",
                reason = DownloadFailureReason.RATE_LIMITED,
                detail = "too many",
                statusCode = 429,
                retryAfterMillis = 1_500L,
                attempts = 1
            ),
            url = url,
            retryPolicy = fastPolicy
        )!!
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, rateLimited.category)
        assertTrue(rateLimited.retryable)
        assertEquals(1_500L, rateLimited.suggestedWaitMs)
        assertEquals(429, rateLimited.httpStatus)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, rateLimited.scope)
        assertEquals("example.com", rateLimited.host)

        val timeout = ErrorClassifier.fromDownloadResult(
            DownloadResult.RetryableError("dl-3", DownloadFailureReason.TIMEOUT, "timeout", attempts = 2),
            url = url,
            retryPolicy = fastPolicy
        )!!
        assertEquals(ViewerErrorCategory.TIMEOUT, timeout.category)
        assertTrue(timeout.retryable)
        assertEquals(300L, timeout.suggestedWaitMs)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, timeout.scope)

        val connection = ErrorClassifier.fromDownloadResult(
            DownloadResult.RetryableError("dl-4", DownloadFailureReason.CONNECTION, "reset", attempts = 1),
            url = url,
            retryPolicy = fastPolicy
        )!!
        assertEquals(ViewerErrorCategory.CONNECTION_FAILED, connection.category)
        assertTrue(connection.retryable)

        val server = ErrorClassifier.fromDownloadResult(
            DownloadResult.RetryableError("dl-5", DownloadFailureReason.SERVER_ERROR, "503", statusCode = 503, attempts = 1),
            url = url,
            retryPolicy = fastPolicy
        )!!
        assertEquals(ViewerErrorCategory.SERVER_ERROR, server.category)
        assertEquals("HTTP_503", server.causeCode)
        assertTrue(server.retryable)
    }

    @Test
    fun `fromDownloadResult는 영구 오류를 원인별로 나눈다`() {
        fun permanent(reason: DownloadFailureReason, status: Int? = null) = ErrorClassifier.fromDownloadResult(
            DownloadResult.PermanentError("dl-p", reason, "detail", status, attempts = 1),
            url = url,
            retryPolicy = fastPolicy
        )!!

        val forbidden = permanent(DownloadFailureReason.FORBIDDEN, 403)
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, forbidden.category)
        assertFalse(forbidden.retryable)
        assertNull(forbidden.suggestedWaitMs)
        assertEquals(403, forbidden.httpStatus)

        val login = permanent(DownloadFailureReason.FORBIDDEN, 401)
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, login.category)

        val notFound = permanent(DownloadFailureReason.NOT_FOUND, 404)
        assertEquals(ViewerErrorCategory.NOT_FOUND, notFound.category)

        val html = permanent(DownloadFailureReason.HTML_PAGE, 200)
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, html.category)
        assertEquals("HTML_PAGE", html.causeCode)

        val notImage = permanent(DownloadFailureReason.NOT_IMAGE, 200)
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, notImage.category)
        assertEquals("NOT_IMAGE", notImage.causeCode)

        val tooSmall = permanent(DownloadFailureReason.TOO_SMALL, 200)
        assertEquals(ViewerErrorCategory.PARSE_OR_EMPTY, tooSmall.category)
        assertEquals("TOO_SMALL", tooSmall.causeCode)

        val invalidUrl = permanent(DownloadFailureReason.INVALID_URL)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, invalidUrl.category)
        assertEquals("INVALID_URL", invalidUrl.causeCode)

        val badRequest = permanent(DownloadFailureReason.BAD_REQUEST, 400)
        assertEquals(ViewerErrorCategory.UNSUPPORTED_SITE, badRequest.category)
        assertEquals("HTTP_400", badRequest.causeCode)
    }

    @Test
    fun `fromDownloadResult는 NeedsBrowser를 캡차와 차단으로 나눈다`() {
        val captcha = ErrorClassifier.fromDownloadResult(
            DownloadResult.NeedsBrowser(
                traceId = "dl-c",
                reason = "captcha",
                host = "img.example.com",
                originalUrl = "https://img.example.com/secret/1.jpg?token=SECRET",
                retryToken = "br-1",
                statusCode = 200
            )
        )!!
        assertEquals(ViewerErrorCategory.AUTH_OR_CAPTCHA, captcha.category)
        assertEquals("CAPTCHA", captcha.causeCode)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, captcha.scope)
        assertEquals("img.example.com", captcha.host)
        assertEquals(200, captcha.httpStatus)
        assertFalse(captcha.retryable)
        assertTrue(captcha.suggestsBrowser)
        assertFalse(captcha.safeSummary.contains("SECRET"))

        val cloudflare = ErrorClassifier.fromDownloadResult(
            DownloadResult.NeedsBrowser(
                traceId = "dl-cf",
                reason = "cloudflare",
                host = "img.example.com",
                originalUrl = "https://img.example.com/1.jpg",
                retryToken = "br-2",
                statusCode = 403
            )
        )!!
        assertEquals(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, cloudflare.category)
        assertEquals("CLOUDFLARE", cloudflare.causeCode)
        assertTrue(cloudflare.suggestsBrowser)
    }

    @Test
    fun `DownloadResult 확장 toViewerError는 같은 결과를 준다`() {
        val result = DownloadResult.PermanentError("dl-x", DownloadFailureReason.NOT_FOUND, "404", 404, 1)
        val error = result.toViewerError(url = url, retryPolicy = fastPolicy)
        assertNotNull(error)
        assertEquals(ViewerErrorCategory.NOT_FOUND, error!!.category)
        assertEquals(ViewerErrorScope.CHAPTER_IMAGE, error.scope)
    }
}
