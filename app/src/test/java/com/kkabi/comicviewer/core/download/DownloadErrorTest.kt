package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.DownloadState
import com.kkabi.comicviewer.core.dig.DigItemState
import com.kkabi.comicviewer.core.error.ErrorClassifier
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import com.kkabi.comicviewer.core.error.ViewerErrorScope
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.SocketTimeoutException

/**
 * 오류 분류(37) · 표준 상태(30) 검증.
 */
class DownloadErrorTest {

    @Test
    fun `세부 실패 이유를 표준 오류 분류로 옮긴다`() {
        assertEquals(DownloadErrorType.HTTP_403, DownloadErrors.fromReason(DownloadFailureReason.FORBIDDEN, 403).type)
        assertEquals(DownloadErrorType.LOGIN_REQUIRED, DownloadErrors.fromReason(DownloadFailureReason.FORBIDDEN, 401).type)
        assertEquals(DownloadErrorType.HTTP_404, DownloadErrors.fromReason(DownloadFailureReason.NOT_FOUND, 404).type)
        assertEquals(DownloadErrorType.HTTP_429, DownloadErrors.fromReason(DownloadFailureReason.RATE_LIMITED, 429).type)
        assertEquals(DownloadErrorType.HTTP_5XX, DownloadErrors.fromReason(DownloadFailureReason.SERVER_ERROR, 503).type)
        assertEquals(DownloadErrorType.TIMEOUT, DownloadErrors.fromReason(DownloadFailureReason.TIMEOUT).type)
        assertEquals(DownloadErrorType.NETWORK_ERROR, DownloadErrors.fromReason(DownloadFailureReason.CONNECTION).type)
        assertEquals(DownloadErrorType.INVALID_IMAGE, DownloadErrors.fromReason(DownloadFailureReason.NOT_IMAGE).type)
        assertEquals(DownloadErrorType.INVALID_IMAGE, DownloadErrors.fromReason(DownloadFailureReason.TOO_SMALL).type)
        assertEquals(DownloadErrorType.INVALID_IMAGE, DownloadErrors.fromReason(DownloadFailureReason.EMPTY_BODY).type)
        assertEquals(DownloadErrorType.HTML_RESPONSE, DownloadErrors.fromReason(DownloadFailureReason.HTML_PAGE).type)
        assertEquals(DownloadErrorType.NEEDS_BROWSER, DownloadErrors.fromReason(DownloadFailureReason.NEEDS_BROWSER).type)
        assertEquals(DownloadErrorType.PARSE_ERROR, DownloadErrors.fromReason(DownloadFailureReason.INVALID_URL).type)
        assertEquals(DownloadErrorType.UNKNOWN, DownloadErrors.fromReason(DownloadFailureReason.UNKNOWN).type)
        assertEquals(
            DownloadErrorType.STORAGE_ERROR,
            DownloadErrors.fromReason(DownloadFailureReason.IO, detail = "No space left on device").type
        )
    }

    @Test
    fun `재시도 가능 여부를 원인에 맞게 정한다`() {
        assertTrue(DownloadErrors.fromReason(DownloadFailureReason.RATE_LIMITED, 429).retryable)
        assertTrue(DownloadErrors.fromReason(DownloadFailureReason.SERVER_ERROR, 503).retryable)
        assertTrue(DownloadErrors.fromReason(DownloadFailureReason.TIMEOUT).retryable)
        assertTrue(DownloadErrors.fromReason(DownloadFailureReason.CONNECTION).retryable)
        assertFalse(DownloadErrors.fromReason(DownloadFailureReason.FORBIDDEN, 403).retryable)
        assertFalse(DownloadErrors.fromReason(DownloadFailureReason.NOT_FOUND, 404).retryable)
        assertFalse(DownloadErrors.fromReason(DownloadFailureReason.HTML_PAGE).retryable)
        assertFalse(DownloadErrors.fromReason(DownloadFailureReason.IO, detail = "No space left").retryable)
    }

    @Test
    fun `DownloadResult 실패를 표준 오류로 옮긴다`() {
        assertNull(DownloadErrors.from(DownloadResult.Success("t", 1, ImageMime.JPEG, null, byteArrayOf(), 1, "image/jpeg")))
        assertNull(DownloadErrors.from(DownloadResult.Cancelled("t")))

        val rateLimited = DownloadResult.RetryableError(
            "t", DownloadFailureReason.RATE_LIMITED, "429", 429, retryAfterMillis = 5000, attempts = 2
        )
        val mapped = DownloadErrors.from(rateLimited)!!
        assertEquals(DownloadErrorType.HTTP_429, mapped.type)
        assertTrue(mapped.retryable)
        assertEquals(5000L, mapped.retryAfterMillis)

        val blocked = DownloadResult.NeedsBrowser("t", "cloudflare", "cdn.example", "https://cdn.example/1.jpg", "br-1", 403)
        assertEquals(DownloadErrorType.NEEDS_BROWSER, DownloadErrors.from(blocked)!!.type)
        val login = blocked.copy(reason = "login_required")
        assertEquals(DownloadErrorType.LOGIN_REQUIRED, DownloadErrors.from(login)!!.type)
    }

    @Test
    fun `P0-2 분류를 표준 오류로 옮긴다`() {
        val rate = ErrorClassifier.classifyHttp(429, url = "https://site.example/a", retryAfterMillis = 2000)
        assertEquals(DownloadErrorType.HTTP_429, DownloadErrors.from(rate).type)
        assertTrue(DownloadErrors.from(rate).retryable)

        val forbidden = ErrorClassifier.classifyHttp(403, url = "https://site.example/a")
        assertEquals(DownloadErrorType.HTTP_403, DownloadErrors.from(forbidden).type)

        val notFound = ErrorClassifier.classifyHttp(404, url = "https://site.example/a")
        assertEquals(DownloadErrorType.HTTP_404, DownloadErrors.from(notFound).type)

        val server = ErrorClassifier.classifyHttp(500, url = "https://site.example/a")
        assertEquals(DownloadErrorType.HTTP_5XX, DownloadErrors.from(server).type)

        val captcha = ErrorClassifier.classifyHttp(
            403, url = "https://site.example/a", bodyHint = "<html>captcha</html>"
        )
        assertEquals(DownloadErrorType.NEEDS_BROWSER, DownloadErrors.from(captcha).type)

        val login = ErrorClassifier.classifyHttp(401, url = "https://site.example/a")
        assertEquals(DownloadErrorType.LOGIN_REQUIRED, DownloadErrors.from(login).type)

        val timeout = ErrorClassifier.classifyThrowable(SocketTimeoutException("read timed out"), url = "https://site.example/a")
        assertEquals(DownloadErrorType.TIMEOUT, DownloadErrors.from(timeout).type)

        val storage = ViewerError(
            category = ViewerErrorCategory.UNKNOWN,
            retryable = false,
            suggestedWaitMs = null,
            safeSummary = "기기에 저장하지 못했어요",
            causeCode = DownloadErrors.CAUSE_STORAGE_WRITE_FAILED,
            scope = ViewerErrorScope.CHAPTER_IMAGE
        )
        assertEquals(DownloadErrorType.STORAGE_ERROR, DownloadErrors.from(storage).type)
    }

    @Test
    fun `사용자 문장은 예외 문자열이 아니고 로그는 민감 값을 가린다`() {
        val error = DownloadErrors.fromReason(
            DownloadFailureReason.FORBIDDEN,
            403,
            detail = "https://cdn.example/1.jpg?token=supersecret Authorization: Bearer abcdef"
        )
        assertTrue(error.userMessage.isNotBlank())
        assertFalse(error.userMessage.contains("supersecret"))
        assertFalse(error.userMessage.contains("Exception"))
        assertFalse(error.logLine().contains("supersecret"))
        assertFalse(error.logLine().contains("Bearer abcdef"))
    }

    @Test
    fun `저장 공간 오류는 사용자에게 필요한 용량과 남은 용량을 알린다`() {
        val shortfall = StorageShortfallInfo(requiredBytes = 3 * 1024 * 1024, availableBytes = 1024 * 1024)
        val error = StorageGuard.errorFor(shortfall)
        assertEquals(DownloadErrorType.STORAGE_ERROR, error.type)
        assertTrue(error.userMessage.contains("3MB"))
        assertTrue(error.userMessage.contains("1MB"))
    }

    @Test
    fun `표준 상태는 기존 상태에서 이어진다`() {
        assertEquals(DownloadStatus.QUEUED, DownloadStatus.of(DigItemState.QUEUED))
        assertEquals(DownloadStatus.DOWNLOADING, DownloadStatus.of(DigItemState.DOWNLOADING))
        assertEquals(DownloadStatus.PAUSED, DownloadStatus.of(DigItemState.PAUSED))
        assertEquals(DownloadStatus.COMPLETED, DownloadStatus.of(DigItemState.COMPLETED))
        assertEquals(DownloadStatus.FAILED, DownloadStatus.of(DigItemState.FAILED))
        assertEquals(DownloadStatus.FAILED, DownloadStatus.of(DigItemState.PARTIAL))
        assertEquals(DownloadStatus.CANCELLED, DownloadStatus.of(DigItemState.CANCELLED))
        assertEquals(DownloadStatus.NEEDS_BROWSER, DownloadStatus.of(DigItemState.NEEDS_BROWSER))
        assertEquals(DownloadStatus.QUEUED, DownloadStatus.of(DigItemState.QUEUED))
        assertEquals(DownloadStatus.QUEUED, DownloadStatus.of(DigItemState.EXTRACTING))
        assertEquals(DownloadStatus.QUEUED, DownloadStatus.of(DigItemState.WAITING_RETRY))

        assertEquals(DownloadStatus.QUEUED, DownloadStatus.of(null as DownloadState?))
        assertEquals(DownloadStatus.DOWNLOADING, DownloadStatus.of(DownloadState.Downloading(1, 3)))
        assertEquals(DownloadStatus.COMPLETED, DownloadStatus.of(DownloadState.Completed(100)))
        assertEquals(DownloadStatus.FAILED, DownloadStatus.of(DownloadState.Failed("실패")))
    }

    @Test
    fun `종료 상태와 다시 시도할 수 있는 상태를 구분한다`() {
        assertTrue(DownloadStatus.COMPLETED.isTerminal)
        assertTrue(DownloadStatus.SKIPPED.isTerminal)
        assertFalse(DownloadStatus.DOWNLOADING.isTerminal)
        assertTrue(DownloadStatus.FAILED.canRetry)
        assertTrue(DownloadStatus.NEEDS_BROWSER.canRetry)
        assertTrue(DownloadStatus.CANCELLED.canRetry)
        assertFalse(DownloadStatus.COMPLETED.canRetry)
        assertNotNull(DownloadErrors.userMessageFor(DownloadErrorType.NEEDS_BROWSER))
    }

    @Test
    fun `기존 DownloadMessages는 그대로 동작한다`() {
        val result = DownloadResult.PermanentError("t", DownloadFailureReason.NOT_FOUND, "404", 404)
        assertNotNull(DownloadMessages.of(result))
        assertEquals(DownloadMessages.ofReason(DownloadFailureReason.TIMEOUT), DownloadMessages.of(result.copy(reason = DownloadFailureReason.TIMEOUT)))
        assertNull(DownloadMessages.of(DownloadResult.Cancelled("t")))
    }
}
