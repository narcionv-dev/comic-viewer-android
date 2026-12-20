package com.kkabi.comicviewer.core.error

import com.kkabi.comicviewer.core.download.DownloadFailureReason
import com.kkabi.comicviewer.core.download.DownloadResult
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.MalformedURLException
import java.net.NoRouteToHostException
import java.net.PortUnreachableException
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URISyntaxException
import java.net.UnknownHostException
import java.time.Instant
import java.time.format.DateTimeFormatter
import javax.net.ssl.SSLException

/**
 * P0-2 — 실패를 [ViewerError]로 분류한다.
 *
 * HTTP 상태·예외 종류·응답 본문 힌트(캡차·로그인·Cloudflare)·메시지를 받아
 * 원인 분류([ViewerErrorCategory]), 재시도 가능 여부, 권장 대기 시간, 가려진 요약을 만든다.
 *
 * 분류기는 상태가 없고(순수 함수) 네트워크를 타지 않아 단위 테스트와 화면(까바)이 그대로 쓴다.
 */
object ErrorClassifier {

    private const val MAX_BODY_HINT_CHARS = 16 * 1024
    private const val MAX_CAUSE_DEPTH = 4

    private val HTTP_STATUS_IN_MESSAGE = Regex("""HTTP\s*(\d{3})""", RegexOption.IGNORE_CASE)

    private val NON_RETRYABLE_SERVER_CODES = setOf(501, 505)

    private val CAPTCHA_MARKERS = listOf(
        "captcha", "recaptcha", "hcaptcha", "turnstile", "cf-chl", "are you a robot",
        "로봇이 아닌지", "자동입력 방지", "보안문자"
    )

    private val LOGIN_MARKERS = listOf(
        "로그인이 필요", "로그인 후", "로그인해 주세요", "로그인 하세요", "회원 전용", "로그인이 필요합니다",
        "login required", "please log in", "please login", "sign in to continue",
        "authentication required", "members only"
    )

    private val CLOUDFLARE_MARKERS = listOf(
        "cf-chl", "challenge-platform", "just a moment", "checking your browser",
        "attention required! | cloudflare", "cloudflare ray id", "enable javascript and cookies to continue"
    )

    private val TIMEOUT_HINTS = listOf("시간 초과", "timeout", "timed out", "너무 늦")
    private val CONNECTION_HINTS = listOf("연결", "connect", "network", "socket", "unreachable", "reset")
    private val UNSUPPORTED_HINTS = listOf(
        "지원하지 않", "마루마루 소설 주소가 아니", "소설 화면의 주소", "회차 주소",
        "지원하지 않는 사이트", "unsupported"
    )
    private val PARSE_HINTS = listOf("찾지 못", "본문", "비어", "형식이 아니", "읽지 못", "파싱", "parse", "empty")

    // ---------------------------------------------------------------- HTTP 상태

    /**
     * HTTP 응답 하나를 분류한다.
     *
     * @param statusCode HTTP 상태 코드.
     * @param url 요청 주소(호스트만 가려서 남긴다).
     * @param retryAfterMillis `Retry-After` 헤더를 밀리초로 읽은 값(없으면 null). 429·408·재시도 가능 5xx에 쓴다.
     * @param bodyHint 응답 본문 앞부분(캡차·로그인·Cloudflare 차단 힌트 판별용, 저장하지 않는다).
     * @param scope 사이트 접속 문제인지 회차 이미지 문제인지.
     * @param retryPolicy 백오프·최대 대기 시간 계산에 쓴다.
     * @param isCloudflare 응답 헤더 `Server`에 cloudflare가 있는지.
     */
    fun classifyHttp(
        statusCode: Int,
        url: String? = null,
        retryAfterMillis: Long? = null,
        bodyHint: String? = null,
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        retryPolicy: RetryPolicy = RetryPolicy.viewer(),
        isCloudflare: Boolean = false
    ): ViewerError {
        val host = ErrorSanitizer.safeHost(url)
        val hint = bodyHint.orEmpty().take(MAX_BODY_HINT_CHARS).lowercase()
        val hasCaptcha = CAPTCHA_MARKERS.any { hint.contains(it) }
        val hasLogin = LOGIN_MARKERS.any { hint.contains(it) }
        val hasCloudflare = CLOUDFLARE_MARKERS.any { hint.contains(it) } ||
            (isCloudflare && hint.contains("<html"))

        fun build(
            category: ViewerErrorCategory,
            retryable: Boolean,
            wait: Long?,
            causeCode: String
        ) = errorOf(category, retryable, wait, causeCode, statusCode, scope, host)

        fun retryWait(): Long = retryAfterMillis?.coerceIn(0L, retryPolicy.maxSuggestedWaitMs)
            ?: retryPolicy.backoffMillis(1)

        return when {
            statusCode == 429 ->
                build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, true, retryWait(), "HTTP_429")

            statusCode == 408 ->
                build(ViewerErrorCategory.TIMEOUT, true, retryWait(), "HTTP_408")

            statusCode == 401 || statusCode == 407 ->
                build(
                    ViewerErrorCategory.AUTH_OR_CAPTCHA,
                    false,
                    null,
                    if (hasLogin) "LOGIN_REQUIRED" else "HTTP_$statusCode"
                )

            statusCode == 403 -> when {
                hasCaptcha -> build(ViewerErrorCategory.AUTH_OR_CAPTCHA, false, null, "CAPTCHA")
                hasLogin -> build(ViewerErrorCategory.AUTH_OR_CAPTCHA, false, null, "LOGIN_REQUIRED")
                isCloudflare || hasCloudflare ->
                    build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, false, null, "CLOUDFLARE")
                else -> build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, false, null, "HTTP_403")
            }

            statusCode == 503 && (isCloudflare || hasCloudflare) ->
                build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, false, null, "CLOUDFLARE")

            statusCode in 500..599 -> {
                val retryable = statusCode !in NON_RETRYABLE_SERVER_CODES
                build(
                    ViewerErrorCategory.SERVER_ERROR,
                    retryable,
                    if (retryable) retryWait() else null,
                    "HTTP_$statusCode"
                )
            }

            statusCode == 404 || statusCode == 410 ->
                build(ViewerErrorCategory.NOT_FOUND, false, null, "HTTP_$statusCode")

            statusCode == 451 ->
                build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, false, null, "HTTP_451")

            statusCode in 400..499 ->
                build(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, "HTTP_$statusCode")

            else -> build(ViewerErrorCategory.UNKNOWN, false, null, "HTTP_$statusCode")
        }
    }

    /** `Retry-After` 헤더(초 숫자 또는 HTTP 날짜)를 밀리초로 읽는다. 읽지 못하면 null. */
    fun parseRetryAfter(
        headerValue: String?,
        nowMillis: Long = System.currentTimeMillis(),
        maxMillis: Long = RetryPolicy.DEFAULT_MAX_SUGGESTED_WAIT_MS
    ): Long? {
        val raw = headerValue?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val cap = maxMillis.coerceAtLeast(0L)
        raw.toLongOrNull()?.let { seconds ->
            return (seconds.coerceAtLeast(0L) * 1000L).coerceAtMost(cap)
        }
        return runCatching {
            val instant = DateTimeFormatter.RFC_1123_DATE_TIME.parse(raw, Instant::from)
            (instant.toEpochMilli() - nowMillis).coerceIn(0L, cap)
        }.getOrNull()
    }

    // ---------------------------------------------------------------- 예외

    /** 예외 종류(시간 초과·DNS·연결 거부·TLS·잘못된 주소 등)로 분류한다. */
    fun classifyThrowable(
        throwable: Throwable,
        url: String? = null,
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        retryPolicy: RetryPolicy = RetryPolicy.viewer()
    ): ViewerError = classifyThrowableInternal(throwable, url, scope, retryPolicy, 0)

    private fun classifyThrowableInternal(
        throwable: Throwable,
        url: String?,
        scope: ViewerErrorScope,
        retryPolicy: RetryPolicy,
        depth: Int
    ): ViewerError {
        if (throwable is ClassifiedError) return throwable.viewerError
        val host = ErrorSanitizer.safeHost(url)
        val message = throwable.message.orEmpty().lowercase()

        fun build(
            category: ViewerErrorCategory,
            retryable: Boolean,
            wait: Long?,
            causeCode: String
        ) = errorOf(category, retryable, wait, causeCode, null, scope, host)

        fun retryWait(): Long = retryPolicy.backoffMillis(1)

        return when (throwable) {
            is SocketTimeoutException ->
                build(ViewerErrorCategory.TIMEOUT, true, retryWait(), "SOCKET_TIMEOUT")

            is InterruptedIOException -> {
                val timedOut = message.contains("timeout") || message.contains("시간 초과") ||
                    message.contains("timed out")
                if (timedOut) build(ViewerErrorCategory.TIMEOUT, true, retryWait(), "CALL_TIMEOUT")
                else build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "INTERRUPTED")
            }

            is UnknownHostException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "DNS")

            is NoRouteToHostException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "NO_ROUTE")

            is ConnectException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "CONNECT")

            is PortUnreachableException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "PORT_UNREACHABLE")

            is SSLException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, false, null, "TLS")

            is MalformedURLException ->
                build(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, "INVALID_URL")

            is URISyntaxException ->
                build(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, "INVALID_URL")

            is SocketException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "SOCKET")

            is IOException ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryWait(), "IO")

            is IllegalArgumentException ->
                build(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, "INVALID_URL")

            else -> {
                val cause = throwable.cause
                if (cause != null && cause !== throwable && depth < MAX_CAUSE_DEPTH &&
                    (cause is IOException || cause is IllegalArgumentException)
                ) {
                    classifyThrowableInternal(cause, url, scope, retryPolicy, depth + 1)
                } else {
                    build(ViewerErrorCategory.UNKNOWN, false, null, throwable.javaClass.simpleName)
                }
            }
        }
    }

    // ---------------------------------------------------------------- HTML·빈 결과

    /**
     * HTTP 200인데 내용을 뽑지 못했거나(이미지 0장·본문 없음) 원본 HTML에 본문이 없을 때 분류한다.
     * 캡차·로그인·Cloudflare 차단 문구가 있으면 그쪽으로, 없으면 [ViewerErrorCategory.PARSE_OR_EMPTY]로 분류한다.
     */
    fun classifyHtml(
        html: String?,
        url: String? = null,
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        retryPolicy: RetryPolicy = RetryPolicy.viewer(),
        fallbackCauseCode: String = "EMPTY_RESULT"
    ): ViewerError {
        val host = ErrorSanitizer.safeHost(url)
        val lower = html.orEmpty().take(MAX_BODY_HINT_CHARS).lowercase()
        val category: ViewerErrorCategory
        val cause: String
        when {
            CAPTCHA_MARKERS.any { lower.contains(it) } -> {
                category = ViewerErrorCategory.AUTH_OR_CAPTCHA
                cause = "CAPTCHA"
            }
            LOGIN_MARKERS.any { lower.contains(it) } -> {
                category = ViewerErrorCategory.AUTH_OR_CAPTCHA
                cause = "LOGIN_REQUIRED"
            }
            CLOUDFLARE_MARKERS.any { lower.contains(it) } -> {
                category = ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED
                cause = "CLOUDFLARE"
            }
            else -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = fallbackCauseCode
            }
        }
        return errorOf(category, false, null, cause, null, scope, host)
    }

    /** HTML/JSON 구조가 바뀌어 아무것도 찾지 못한 빈 결과를 분류한다. */
    fun parseOrEmpty(
        url: String? = null,
        causeCode: String = "EMPTY_RESULT",
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        retryPolicy: RetryPolicy = RetryPolicy.viewer()
    ): ViewerError {
        val host = ErrorSanitizer.safeHost(url)
        return errorOf(ViewerErrorCategory.PARSE_OR_EMPTY, false, null, causeCode, null, scope, host)
    }

    /** 지원하지 않는 주소·도메인·파서 없음(SPA 원본 HTML 등)을 분류한다. */
    fun unsupportedSite(
        url: String? = null,
        causeCode: String = "UNSUPPORTED_SITE",
        retryPolicy: RetryPolicy = RetryPolicy.viewer()
    ): ViewerError {
        val host = ErrorSanitizer.safeHost(url)
        return errorOf(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, causeCode, null, ViewerErrorScope.SITE_CONNECTION, host)
    }

    // ---------------------------------------------------------------- 문자열 메시지(기존 예외 호환)

    /**
     * 기존 예외가 가진 한국어 메시지만 있을 때 분류한다(`HTTP 503`·`시간 초과`·`지원하지 않아요` 같은 단서).
     * 새 코드는 이 경로 대신 HTTP·예외를 직접 분류해 넘긴다.
     */
    fun fromMessage(
        message: String?,
        httpStatus: Int? = null,
        url: String? = null,
        scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
        retryPolicy: RetryPolicy = RetryPolicy.viewer()
    ): ViewerError {
        val text = message.orEmpty()
        val host = ErrorSanitizer.safeHost(url)
        if (httpStatus != null) {
            return classifyHttp(httpStatus, url, bodyHint = text, scope = scope, retryPolicy = retryPolicy)
        }
        HTTP_STATUS_IN_MESSAGE.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull()?.let { code ->
            return classifyHttp(code, url, bodyHint = text, scope = scope, retryPolicy = retryPolicy)
        }
        val lower = text.lowercase()

        fun build(
            category: ViewerErrorCategory,
            retryable: Boolean,
            wait: Long?,
            causeCode: String
        ) = errorOf(category, retryable, wait, causeCode, null, scope, host)

        return when {
            CAPTCHA_MARKERS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.AUTH_OR_CAPTCHA, false, null, "CAPTCHA")
            LOGIN_MARKERS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.AUTH_OR_CAPTCHA, false, null, "LOGIN_REQUIRED")
            CLOUDFLARE_MARKERS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED, false, null, "CLOUDFLARE")
            TIMEOUT_HINTS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.TIMEOUT, true, retryPolicy.backoffMillis(1), "TIMEOUT")
            UNSUPPORTED_HINTS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.UNSUPPORTED_SITE, false, null, "UNSUPPORTED_SITE")
            CONNECTION_HINTS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.CONNECTION_FAILED, true, retryPolicy.backoffMillis(1), "CONNECTION")
            PARSE_HINTS.any { lower.contains(it) } ->
                build(ViewerErrorCategory.PARSE_OR_EMPTY, false, null, "PARSE_OR_EMPTY")
            else -> build(ViewerErrorCategory.UNKNOWN, false, null, "UNKNOWN")
        }
    }

    // ---------------------------------------------------------------- 이미지 다운로드 결과

    /**
     * [DownloadEngine][com.kkabi.comicviewer.core.download.DownloadEngine]의 결과를 [ViewerError]로 바꾼다.
     * 성공·취소는 null.
     */
    fun fromDownloadResult(
        result: DownloadResult,
        url: String? = null,
        retryPolicy: RetryPolicy = RetryPolicy.viewer()
    ): ViewerError? {
        val scope = ViewerErrorScope.CHAPTER_IMAGE
        return when (result) {
            is DownloadResult.Success, is DownloadResult.Cancelled -> null

            is DownloadResult.NeedsBrowser -> {
                val host = ErrorSanitizer.safeHost(result.host)
                    ?: ErrorSanitizer.safeHost(result.originalUrl)
                    ?: ErrorSanitizer.safeHost(url)
                val captcha = result.reason.contains("captcha", ignoreCase = true)
                val category = if (captcha) ViewerErrorCategory.AUTH_OR_CAPTCHA
                else ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED
                val cause = result.reason.trim().uppercase().replace('-', '_').ifEmpty { "NEEDS_BROWSER" }
                errorOf(category, false, null, cause, result.statusCode, scope, host)
            }

            is DownloadResult.RetryableError -> {
                val host = ErrorSanitizer.safeHost(url)
                val wait = result.retryAfterMillis?.coerceIn(0L, retryPolicy.maxSuggestedWaitMs)
                    ?: retryPolicy.backoffMillis(1)
                fromReason(result.reason, retryable = true, suggestedWaitMs = wait, statusCode = result.statusCode, scope = scope, host = host)
            }

            is DownloadResult.PermanentError -> {
                val host = ErrorSanitizer.safeHost(url)
                fromReason(result.reason, retryable = false, suggestedWaitMs = null, statusCode = result.statusCode, scope = scope, host = host)
            }
        }
    }

    private fun fromReason(
        reason: DownloadFailureReason,
        retryable: Boolean,
        suggestedWaitMs: Long?,
        statusCode: Int?,
        scope: ViewerErrorScope,
        host: String?
    ): ViewerError {
        val category: ViewerErrorCategory
        val cause: String
        when (reason) {
            DownloadFailureReason.INVALID_URL -> {
                category = ViewerErrorCategory.UNSUPPORTED_SITE
                cause = "INVALID_URL"
            }
            DownloadFailureReason.BAD_REQUEST -> {
                category = ViewerErrorCategory.UNSUPPORTED_SITE
                cause = "HTTP_${statusCode ?: 400}"
            }
            DownloadFailureReason.FORBIDDEN -> {
                if (statusCode == 401 || statusCode == 407) {
                    category = ViewerErrorCategory.AUTH_OR_CAPTCHA
                    cause = "LOGIN_REQUIRED"
                } else {
                    category = ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED
                    cause = "HTTP_${statusCode ?: 403}"
                }
            }
            DownloadFailureReason.NOT_FOUND -> {
                category = ViewerErrorCategory.NOT_FOUND
                cause = "HTTP_${statusCode ?: 404}"
            }
            DownloadFailureReason.RATE_LIMITED -> {
                category = ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED
                cause = "HTTP_${statusCode ?: 429}"
            }
            DownloadFailureReason.SERVER_ERROR -> {
                category = ViewerErrorCategory.SERVER_ERROR
                cause = "HTTP_${statusCode ?: 500}"
            }
            DownloadFailureReason.TIMEOUT -> {
                category = ViewerErrorCategory.TIMEOUT
                cause = "TIMEOUT"
            }
            DownloadFailureReason.CONNECTION -> {
                category = ViewerErrorCategory.CONNECTION_FAILED
                cause = "CONNECTION"
            }
            DownloadFailureReason.IO -> {
                category = ViewerErrorCategory.UNKNOWN
                cause = "IO"
            }
            DownloadFailureReason.EMPTY_BODY -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = "EMPTY_BODY"
            }
            DownloadFailureReason.HTML_PAGE -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = "HTML_PAGE"
            }
            DownloadFailureReason.NOT_IMAGE -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = "NOT_IMAGE"
            }
            DownloadFailureReason.TOO_SMALL -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = "TOO_SMALL"
            }
            DownloadFailureReason.TOO_LARGE -> {
                category = ViewerErrorCategory.PARSE_OR_EMPTY
                cause = "TOO_LARGE"
            }
            DownloadFailureReason.NEEDS_BROWSER -> {
                category = ViewerErrorCategory.AUTH_OR_CAPTCHA
                cause = "NEEDS_BROWSER"
            }
            DownloadFailureReason.UNKNOWN -> {
                category = ViewerErrorCategory.UNKNOWN
                cause = "UNKNOWN"
            }
        }
        return errorOf(
            category,
            retryable,
            if (retryable) suggestedWaitMs else null,
            cause,
            statusCode,
            scope,
            host
        )
    }

    private fun errorOf(
        category: ViewerErrorCategory,
        retryable: Boolean,
        suggestedWaitMs: Long?,
        causeCode: String?,
        httpStatus: Int?,
        scope: ViewerErrorScope,
        host: String?
    ): ViewerError = ViewerError(
        category = category,
        retryable = retryable,
        suggestedWaitMs = suggestedWaitMs,
        safeSummary = ErrorSanitizer.safeSummary(category, httpStatus, host),
        causeCode = causeCode,
        httpStatus = httpStatus,
        scope = scope,
        host = host
    )
}

/** [DownloadResult]를 바로 [ViewerError]로 바꾸는 편의 확장(성공·취소는 null). */
fun DownloadResult.toViewerError(
    url: String? = null,
    retryPolicy: RetryPolicy = RetryPolicy.viewer()
): ViewerError? = ErrorClassifier.fromDownloadResult(this, url, retryPolicy)
