package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.source.BrowserRequirement

/**
 * 응답 검증 설정.
 *
 * 만화 사이트는 실패해도 HTTP 200으로 HTML 오류 페이지를 보내는 경우가 많다.
 * 그래서 상태 코드 하나만 보지 않고 상태 · Content-Type · Content-Length · 실제 본문 크기 ·
 * 매직바이트 · HTML/차단 표식을 차례로 검사한다.
 *
 * @property minBodySize 이보다 작으면 오류 응답으로 본다(사이트·엔진 설정으로 바꿀 수 있다).
 * @property maxBodySize 이미지 한 장의 상한.
 * @property allowedContentTypes 이미지로 받아 줄 Content-Type. 비어 있으면 Content-Type은 힌트로만 쓴다.
 * @property rejectHtml HTML(오류 페이지)을 받으면 거절한다.
 * @property challengeMarkers 응답 앞부분에 보이면 [ResponseVerdict.NeedsBrowser]로 판정할 문자열.
 */
data class ResponseValidationConfig(
    val minBodySize: Long = ImageValidation.MIN_BYTES,
    val maxBodySize: Long = ImageValidation.MAX_BYTES,
    val allowedContentTypes: Set<String> = DEFAULT_ALLOWED_CONTENT_TYPES,
    val rejectHtml: Boolean = true,
    val challengeMarkers: List<String> = BrowserRequirement.DEFAULT_CHALLENGE_MARKERS
) {
    companion object {
        /** 이미지로 허용하는 Content-Type(표준 + 일부 서버가 쓰는 값). */
        val DEFAULT_ALLOWED_CONTENT_TYPES: Set<String> = setOf(
            "image/jpeg",
            "image/jpg",
            "image/pjpeg",
            "image/png",
            "image/apng",
            "image/gif",
            "image/webp",
            "image/avif",
            "image/bmp",
            "image/x-ms-bmp",
            "image/heic",
            "image/heif",
            "image/tiff",
            "image/x-icon",
            "image/vnd.microsoft.icon",
            "application/octet-stream"
        )

        val DEFAULT: ResponseValidationConfig = ResponseValidationConfig()
    }
}

/** 응답 하나를 검증한 결론. */
sealed interface ResponseVerdict {
    /** 이미지로 받아도 된다. */
    data class Accept(val mime: ImageMime) : ResponseVerdict

    /** 사람이 브라우저에서 한 번 통과해야 한다(자동 재시도 금지). */
    data class NeedsBrowser(val reason: String, val statusCode: Int?) : ResponseVerdict

    /** 잠시 뒤 다시 해 볼 수 있다(429·5xx·끊긴 본문). */
    data class Retryable(
        val reason: DownloadFailureReason,
        val detail: String,
        val retryAfterMillis: Long? = null,
        val statusCode: Int? = null
    ) : ResponseVerdict

    /** 다시 해도 결과가 같다(400·404·HTML·이미지 아님·너무 작음). */
    data class Reject(
        val reason: DownloadFailureReason,
        val detail: String,
        val statusCode: Int? = null
    ) : ResponseVerdict
}

/**
 * 이미지 응답을 여러 겹으로 검증한다([ResponseValidationConfig] 참고).
 *
 * [ImageValidation]의 순수 검사(매직바이트·HTML 흔적·최소 크기)를 그대로 쓰고, 그 위에
 * HTTP 상태·Content-Type·Content-Length·차단 표식(브라우저 필요) 판정을 얹는다.
 * [DownloadEngine]과 [com.kkabi.comicviewer.core.dig.DigDownloadQueue]가 같은 규칙을 공유한다.
 */
class ResponseValidator(private val config: ResponseValidationConfig = ResponseValidationConfig.DEFAULT) {

    /** HTTP 상태·헤더·본문 앞부분을 보고 판정한다(본문을 다 받기 전). */
    fun validateHead(
        statusCode: Int,
        contentType: String?,
        contentLength: Long?,
        serverHeader: String?,
        head: ByteArray,
        challengeMarkers: List<String> = config.challengeMarkers,
        minBodySize: Long = config.minBodySize
    ): ResponseVerdict {
        val declaredType = contentType?.substringBefore(';')?.trim()?.lowercase().orEmpty()
        val looksHtml = declaredType == "text/html" || declaredType == "application/xhtml+xml" ||
            ImageValidation.looksLikeHtml(head)
        val marker = ImageValidation.findChallengeMarker(head, challengeMarkers)

        // 1) 브라우저가 필요한 차단 페이지 — 자동으로 풀지 않고 NeedsBrowser.
        if (looksHtml && marker != null) {
            return ResponseVerdict.NeedsBrowser(reasonForMarker(marker), statusCode)
        }
        val cloudflare = serverHeader?.contains("cloudflare", ignoreCase = true) == true
        if (looksHtml && cloudflare && (statusCode == 403 || statusCode == 503)) {
            return ResponseVerdict.NeedsBrowser("cloudflare", statusCode)
        }

        // 2) 로그인 안내 페이지(200으로 오는 경우 포함) — 로그인이 필요하다고 알린다.
        if (statusCode == 401 || (looksHtml && containsLoginMarker(head))) {
            return ResponseVerdict.NeedsBrowser("login_required", statusCode)
        }

        // 3) 상태 코드 — 재시도할 것과 아닌 것을 나눈다.
        if (statusCode == 429) {
            return ResponseVerdict.Retryable(
                DownloadFailureReason.RATE_LIMITED,
                "요청이 너무 잦아요(429).",
                statusCode = statusCode
            )
        }
        if (statusCode in RETRYABLE_STATUS) {
            return ResponseVerdict.Retryable(
                DownloadFailureReason.SERVER_ERROR,
                "서버가 잠시 응답하지 못해요($statusCode).",
                statusCode = statusCode
            )
        }
        if (statusCode == 401) {
            return ResponseVerdict.Reject(DownloadFailureReason.FORBIDDEN, "로그인이 필요해요(401).", statusCode)
        }
        if (statusCode == 403) {
            return ResponseVerdict.Reject(DownloadFailureReason.FORBIDDEN, "HTTP 403", statusCode)
        }
        if (statusCode == 404 || statusCode == 410) {
            return ResponseVerdict.Reject(DownloadFailureReason.NOT_FOUND, "HTTP $statusCode", statusCode)
        }
        if (statusCode !in 200..299) {
            return ResponseVerdict.Reject(DownloadFailureReason.BAD_REQUEST, "HTTP $statusCode", statusCode)
        }

        // 4) Content-Length 상한.
        if (contentLength != null && contentLength > config.maxBodySize) {
            return ResponseVerdict.Reject(
                DownloadFailureReason.TOO_LARGE,
                "Content-Length가 상한(${config.maxBodySize}B)보다 커요($contentLength).",
                statusCode
            )
        }

        // 5) 200인데 HTML이면 오류 페이지다.
        if (config.rejectHtml && looksHtml) {
            return ResponseVerdict.Reject(
                DownloadFailureReason.HTML_PAGE,
                "서버가 이미지 대신 HTML을 보냈어요(${contentType ?: "형식 없음"}).",
                statusCode
            )
        }

        // 6) Content-Type 허용 목록(명시적으로 이미지가 아닌 형식이면 거절).
        if (declaredType.isNotEmpty() && !declaredType.startsWith("image/") && declaredType != "application/octet-stream") {
            return ResponseVerdict.Reject(
                DownloadFailureReason.NOT_IMAGE,
                "이미지가 아닌 Content-Type이에요($declaredType).",
                statusCode
            )
        }
        if (config.allowedContentTypes.isNotEmpty() && declaredType.isNotEmpty() &&
            declaredType !in config.allowedContentTypes && !declaredType.startsWith("image/")
        ) {
            return ResponseVerdict.Reject(
                DownloadFailureReason.NOT_IMAGE,
                "허용하지 않는 Content-Type이에요($declaredType).",
                statusCode
            )
        }

        // 7) 본문 앞부분(매직바이트·HTML 흔적) 선확인 — 잘못된 본문을 디스크에 쓰지 않는다.
        return when (val verdict = ImageValidation.inspect(head, 0L, contentType, finished = false, minBytes = minBodySize)) {
            is ImageValidation.Verdict.Rejected -> ResponseVerdict.Reject(verdict.reason, verdict.detail, statusCode)
            is ImageValidation.Verdict.Accepted -> ResponseVerdict.Accept(verdict.mime)
        }
    }

    /**
     * 본문을 끝까지 받은 뒤 최종 판정.
     *
     * @param declaredLength 서버가 알린 Content-Length(압축 해제 전 길이. 모르면 null 또는 음수).
     * @param actualLength 실제로 받은 바이트 수.
     */
    fun validateComplete(
        head: ByteArray,
        actualLength: Long,
        contentType: String?,
        declaredLength: Long? = null,
        minBodySize: Long = config.minBodySize
    ): ResponseVerdict {
        if (actualLength > config.maxBodySize) {
            return ResponseVerdict.Reject(
                DownloadFailureReason.TOO_LARGE,
                "이미지가 상한(${config.maxBodySize}B)보다 커요.",
                statusCode = 200
            )
        }
        if (declaredLength != null && declaredLength >= 0L && declaredLength != actualLength) {
            // 서버가 알린 길이보다 적게/많이 받았다 — 연결이 중간에 끊겼을 수 있다.
            return ResponseVerdict.Retryable(
                DownloadFailureReason.IO,
                "본문 길이가 Content-Length와 달라요($actualLength/$declaredLength).",
                statusCode = 200
            )
        }
        return when (val verdict = ImageValidation.inspect(head, actualLength, contentType, finished = true, minBytes = minBodySize)) {
            is ImageValidation.Verdict.Rejected -> ResponseVerdict.Reject(verdict.reason, verdict.detail, 200)
            is ImageValidation.Verdict.Accepted -> ResponseVerdict.Accept(verdict.mime)
        }
    }

    private fun reasonForMarker(marker: String): String = when {
        marker.contains("captcha") -> "captcha"
        marker.contains("ddos") -> "ddos_guard"
        marker.contains("login") -> "login_required"
        else -> "cloudflare"
    }

    private fun containsLoginMarker(head: ByteArray): Boolean {
        val text = String(head, Charsets.UTF_8).lowercase()
        return LOGIN_MARKERS.any { text.contains(it) }
    }

    companion object {
        /** 이미지 응답 대신 돌아온 HTML이 로그인 안내 페이지인지 판별할 표식(소문자). */
        val LOGIN_MARKERS: List<String> = listOf(
            "login required", "please log in", "please login", "sign in to continue",
            "authentication required", "members only", "로그인이 필요", "로그인 후", "회원 전용"
        )

        /** 지수 백오프로 다시 시도할 가치가 있는 5xx. */
        val RETRYABLE_STATUS: Set<Int> = setOf(500, 502, 503, 504, 520, 521, 522, 523, 524, 525, 527, 529, 599)
    }
}
