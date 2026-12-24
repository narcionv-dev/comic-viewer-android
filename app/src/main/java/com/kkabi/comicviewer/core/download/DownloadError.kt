package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.error.ErrorSanitizer
import com.kkabi.comicviewer.core.error.ViewerError
import com.kkabi.comicviewer.core.error.ViewerErrorCategory
import java.io.InterruptedIOException
import java.net.SocketTimeoutException

/**
 * 다운로드 실패의 원인 한 가지(다운로드 엔진 표준 분류).
 *
 * 예외 문자열(`Exception.toString()`)을 화면에 그대로 내보내지 않기 위해 원인을 이 열거형으로 모은다.
 * 화면은 [DownloadError.type]만 보고 원인별 안내·재시도 버튼·「브라우저로 열기」를 고른다.
 * 기존 [DownloadFailureReason](세부 이유) · [com.kkabi.comicviewer.core.error.ViewerError](P0-2 분류)는
 * 그대로 두고 이 열거형으로 변환만 한다(기존 화면·테스트 호환).
 */
enum class DownloadErrorType {
    /** 연결 거부·DNS·연결 끊김·기타 네트워크 오류. */
    NETWORK_ERROR,

    /** 연결·읽기·호출 시간 초과. */
    TIMEOUT,

    /** HTTP 403 — 사이트가 요청을 막았다. */
    HTTP_403,

    /** HTTP 404·410 — 이미지가 없다. */
    HTTP_404,

    /** HTTP 429 — 요청이 너무 잦다(`Retry-After` 우선). */
    HTTP_429,

    /** HTTP 5xx — 서버 쪽 일시 오류. */
    HTTP_5XX,

    /** 받은 본문이 이미지가 아니거나 너무 작다(매직바이트 불일치·빈 본문·상한 초과). */
    INVALID_IMAGE,

    /** 서버가 이미지 대신 HTML(오류·안내 페이지)을 보냈다. */
    HTML_RESPONSE,

    /** 로그인이 필요하다(401·로그인 안내 페이지). */
    LOGIN_REQUIRED,

    /** Cloudflare·캡차·브라우저 흐름이 필요하다(자동 우회하지 않는다). */
    NEEDS_BROWSER,

    /** 주소·회차·이미지 목록을 해석하지 못했다(파싱 실패·지원하지 않는 주소·이미지 0장). */
    PARSE_ERROR,

    /** 저장 공간이 부족하거나 디스크에 쓰지 못했다. */
    STORAGE_ERROR,

    /** 분류하지 못한 오류. */
    UNKNOWN
}

/**
 * 분류된 다운로드 오류 하나.
 *
 * @property type 표준 원인 분류(화면 분기용).
 * @property retryable 지금 다시 시도해 볼 가치가 있는지.
 * @property userMessage 사용자에게 그대로 보여 줄 쉬운 문장.
 * @property detail 개발용 상세(민감 정보 가림). Logcat에만 쓴다 — 화면에 그대로 내보내지 않는다.
 * @property httpStatus HTTP 상태(알 수 없으면 null).
 * @property retryAfterMillis 429의 `Retry-After`(밀리초, 없으면 null).
 */
data class DownloadError(
    val type: DownloadErrorType,
    val retryable: Boolean,
    val userMessage: String,
    val detail: String = "",
    val httpStatus: Int? = null,
    val retryAfterMillis: Long? = null
) {
    /** 로그에 남길 안전한 한 줄(상세의 민감 정보를 한 번 더 가린다). */
    fun logLine(): String = buildString {
        append(type.name)
        if (httpStatus != null) append(" HTTP ").append(httpStatus)
        if (retryable) append(" retryable")
        if (detail.isNotBlank()) append(" · ").append(ErrorSanitizer.maskSecrets(detail))
    }
}

/** [DownloadResult] · [ViewerError] · 예외를 표준 [DownloadError]로 바꾸는 변환기. */
object DownloadErrors {

    /** 결과가 실패면 [DownloadError], 성공·취소면 null. */
    fun from(result: DownloadResult): DownloadError? = when (result) {
        is DownloadResult.Success, is DownloadResult.Cancelled -> null
        is DownloadResult.NeedsBrowser -> DownloadError(
            type = if (result.reason.contains("login", ignoreCase = true)) {
                DownloadErrorType.LOGIN_REQUIRED
            } else {
                DownloadErrorType.NEEDS_BROWSER
            },
            retryable = false,
            userMessage = if (result.reason.contains("login", ignoreCase = true)) {
                userMessageFor(DownloadErrorType.LOGIN_REQUIRED)
            } else {
                "사이트가 브라우저 확인을 요구해요. 브라우저로 한 번 연 뒤 다시 시도해 주세요."
            },
            detail = "needs browser: ${result.reason}",
            httpStatus = result.statusCode
        )

        is DownloadResult.PermanentError -> fromReason(result.reason, result.statusCode, result.detail)
        is DownloadResult.RetryableError -> fromReason(
            reason = result.reason,
            statusCode = result.statusCode,
            detail = result.detail,
            retryAfterMillis = result.retryAfterMillis,
            forceRetryable = true
        )
    }

    /** 세부 이유([DownloadFailureReason])를 표준 원인으로 옮긴다. */
    fun fromReason(
        reason: DownloadFailureReason,
        statusCode: Int? = null,
        detail: String = "",
        retryAfterMillis: Long? = null,
        forceRetryable: Boolean = false
    ): DownloadError {
        val type = when (reason) {
            DownloadFailureReason.INVALID_URL -> DownloadErrorType.PARSE_ERROR
            DownloadFailureReason.IO ->
                if (detail.contains("No space left", ignoreCase = true) ||
                    detail.contains("ENOSPC", ignoreCase = true) ||
                    detail.contains("공간")
                ) DownloadErrorType.STORAGE_ERROR else DownloadErrorType.NETWORK_ERROR
            DownloadFailureReason.BAD_REQUEST -> when {
                statusCode == 401 -> DownloadErrorType.LOGIN_REQUIRED
                statusCode == 403 -> DownloadErrorType.HTTP_403
                statusCode == 404 || statusCode == 410 -> DownloadErrorType.HTTP_404
                statusCode == 429 -> DownloadErrorType.HTTP_429
                statusCode != null && statusCode in 500..599 -> DownloadErrorType.HTTP_5XX
                else -> DownloadErrorType.UNKNOWN
            }

            DownloadFailureReason.FORBIDDEN ->
                if (statusCode == 401) DownloadErrorType.LOGIN_REQUIRED else DownloadErrorType.HTTP_403

            DownloadFailureReason.NOT_FOUND -> DownloadErrorType.HTTP_404
            DownloadFailureReason.RATE_LIMITED -> DownloadErrorType.HTTP_429
            DownloadFailureReason.SERVER_ERROR -> DownloadErrorType.HTTP_5XX
            DownloadFailureReason.TIMEOUT -> DownloadErrorType.TIMEOUT
            DownloadFailureReason.CONNECTION -> DownloadErrorType.NETWORK_ERROR
            DownloadFailureReason.EMPTY_BODY,
            DownloadFailureReason.NOT_IMAGE,
            DownloadFailureReason.TOO_SMALL,
            DownloadFailureReason.TOO_LARGE -> DownloadErrorType.INVALID_IMAGE

            DownloadFailureReason.HTML_PAGE -> DownloadErrorType.HTML_RESPONSE
            DownloadFailureReason.NEEDS_BROWSER -> DownloadErrorType.NEEDS_BROWSER
            DownloadFailureReason.UNKNOWN -> DownloadErrorType.UNKNOWN
        }
        val retryable = when {
            forceRetryable -> true
            type == DownloadErrorType.HTTP_429 -> true
            type == DownloadErrorType.HTTP_5XX -> statusCode != 501 && statusCode != 505
            type == DownloadErrorType.TIMEOUT || type == DownloadErrorType.NETWORK_ERROR -> true
            else -> false
        }
        return DownloadError(
            type = type,
            retryable = retryable,
            userMessage = userMessageFor(type),
            detail = detail,
            httpStatus = statusCode,
            retryAfterMillis = retryAfterMillis
        )
    }

    /** P0-2 분류([ViewerError])를 표준 원인으로 옮긴다(기존 파서·화면 추출 오류와 이어진다). */
    fun from(viewer: ViewerError): DownloadError {
        val status = viewer.httpStatus
        val cause = viewer.causeCode.orEmpty()
        val type = when {
            cause == CAUSE_STORAGE_WRITE_FAILED || cause == "STORAGE_ERROR" || cause == "NO_SPACE" ->
                DownloadErrorType.STORAGE_ERROR

            cause == "CAPTCHA" || cause == "CLOUDFLARE" || cause == "DDOS_GUARD" ->
                DownloadErrorType.NEEDS_BROWSER

            cause == "LOGIN_REQUIRED" -> DownloadErrorType.LOGIN_REQUIRED

            viewer.category == ViewerErrorCategory.TIMEOUT -> DownloadErrorType.TIMEOUT
            viewer.category == ViewerErrorCategory.CONNECTION_FAILED -> DownloadErrorType.NETWORK_ERROR
            viewer.category == ViewerErrorCategory.SERVER_ERROR -> DownloadErrorType.HTTP_5XX
            viewer.category == ViewerErrorCategory.NOT_FOUND -> DownloadErrorType.HTTP_404
            viewer.category == ViewerErrorCategory.PARSE_OR_EMPTY -> DownloadErrorType.PARSE_ERROR
            viewer.category == ViewerErrorCategory.UNSUPPORTED_SITE -> DownloadErrorType.PARSE_ERROR
            viewer.category == ViewerErrorCategory.AUTH_OR_CAPTCHA -> DownloadErrorType.LOGIN_REQUIRED
            viewer.category == ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED -> when {
                status == 429 -> DownloadErrorType.HTTP_429
                status == 403 -> DownloadErrorType.HTTP_403
                cause == "HTTP_403" -> DownloadErrorType.HTTP_403
                else -> DownloadErrorType.HTTP_403
            }

            else -> when (status) {
                401 -> DownloadErrorType.LOGIN_REQUIRED
                403 -> DownloadErrorType.HTTP_403
                404, 410 -> DownloadErrorType.HTTP_404
                429 -> DownloadErrorType.HTTP_429
                in 500..599 -> DownloadErrorType.HTTP_5XX
                else -> DownloadErrorType.UNKNOWN
            }
        }
        return DownloadError(
            type = type,
            retryable = viewer.retryable,
            userMessage = userMessageFor(type),
            detail = viewer.safeSummary,
            httpStatus = status,
            retryAfterMillis = viewer.suggestedWaitMs
        )
    }

    /** 예외를 표준 원인으로 옮긴다(네트워크·시간 초과 위주, 나머지는 UNKNOWN). */
    fun fromThrowable(throwable: Throwable, detail: String = ""): DownloadError {
        val type = when (throwable) {
            is SocketTimeoutException, is InterruptedIOException -> DownloadErrorType.TIMEOUT
            is java.io.IOException -> DownloadErrorType.NETWORK_ERROR
            else -> DownloadErrorType.UNKNOWN
        }
        return DownloadError(
            type = type,
            retryable = type == DownloadErrorType.TIMEOUT || type == DownloadErrorType.NETWORK_ERROR,
            userMessage = userMessageFor(type),
            detail = detail.ifBlank { throwable.message.orEmpty() }
        )
    }

    /** 저장 공간 부족·디스크 쓰기 실패. */
    fun storage(detail: String): DownloadError = DownloadError(
        type = DownloadErrorType.STORAGE_ERROR,
        retryable = false,
        userMessage = userMessageFor(DownloadErrorType.STORAGE_ERROR),
        detail = detail
    )

    /** 파싱·이미지 목록 추출 실패. */
    fun parse(detail: String, userMessage: String = userMessageFor(DownloadErrorType.PARSE_ERROR)): DownloadError =
        DownloadError(
            type = DownloadErrorType.PARSE_ERROR,
            retryable = false,
            userMessage = userMessage,
            detail = detail
        )

    /** 원인별 기본 사용자 문장(쉬운 말). */
    fun userMessageFor(type: DownloadErrorType): String = when (type) {
        DownloadErrorType.NETWORK_ERROR -> "네트워크 연결이 끊겼어요. 연결을 확인한 뒤 다시 시도해 주세요."
        DownloadErrorType.TIMEOUT -> "이미지 응답이 너무 늦어요(시간 초과)."
        DownloadErrorType.HTTP_403 -> "사이트가 이미지 요청을 막았어요(403)."
        DownloadErrorType.HTTP_404 -> "이미지를 찾지 못했어요(404)."
        DownloadErrorType.HTTP_429 -> "사이트가 요청을 제한했어요(429). 잠시 뒤 다시 시도해 주세요."
        DownloadErrorType.HTTP_5XX -> "사이트 서버가 잠시 응답하지 못해요."
        DownloadErrorType.INVALID_IMAGE -> "받은 내용이 올바른 이미지가 아니에요."
        DownloadErrorType.HTML_RESPONSE -> "사이트가 이미지 대신 오류 페이지를 보냈어요."
        DownloadErrorType.LOGIN_REQUIRED -> "로그인이 필요해요. 브라우저로 로그인한 뒤 다시 시도해 주세요."
        DownloadErrorType.NEEDS_BROWSER -> "브라우저에서 해당 페이지를 한 번 연 뒤 다시 시도해 주세요."
        DownloadErrorType.PARSE_ERROR -> "페이지에서 이미지를 찾지 못했어요."
        DownloadErrorType.STORAGE_ERROR -> "저장 공간이 부족하거나 기기에 저장하지 못했어요."
        DownloadErrorType.UNKNOWN -> "이미지를 받지 못했어요."
    }

    /** 저장소 오류 원인 코드(P0-2 [ViewerError.causeCode]와 같은 값). */
    const val CAUSE_STORAGE_WRITE_FAILED = "STORAGE_WRITE_FAILED"
}

/** 화면이 결과에서 바로 읽을 수 있는 사용자 문장(성공·취소는 null). */
fun DownloadResult?.userMessage(): String? = when (this) {
    null, is DownloadResult.Success, is DownloadResult.Cancelled -> null
    else -> DownloadErrors.from(this)?.userMessage
}
