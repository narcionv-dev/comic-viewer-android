package com.kkabi.comicviewer.core.error

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * P0-2 — 화면·추출·다운로드가 실패한 **원인 한 가지**.
 *
 * 화면(까바)은 문자열을 눈으로 검사하지 않고 이 값만 보고 원인별 안내·재시도 버튼·부가 행동을 고른다.
 * [safeSummary]에는 주소의 경로·쿼리·사용자 정보·API 키가 절대 들어가지 않는다(호스트 이름만 남는다).
 */
enum class ViewerErrorCategory {
    /** DNS 실패·연결 거부·네트워크 없음·연결 끊김(일시적일 수 있음). */
    CONNECTION_FAILED,

    /** 연결·읽기·호출 시간 초과. */
    TIMEOUT,

    /** HTTP 429·403·Cloudflare/WAF 차단 — 요청 제한 또는 접근 차단. */
    RATE_LIMITED_OR_BLOCKED,

    /** 로그인 필요(401)·캡차/사람 확인 요구. */
    AUTH_OR_CAPTCHA,

    /** 지원하지 않는 주소·스킴·도메인, 맞는 파서 없음(SPA 원본 HTML 등). */
    UNSUPPORTED_SITE,

    /** HTTP 5xx — 사이트 서버 오류. */
    SERVER_ERROR,

    /** HTML/JSON 구조가 바뀌었거나 이미지·회차 목록이 0개(파싱 실패·빈 응답). */
    PARSE_OR_EMPTY,

    /** HTTP 404·410 — 페이지가 사라졌거나 주소가 없다. */
    NOT_FOUND,

    /** 분류하지 못한 오류. */
    UNKNOWN
}

/** 진단 범위 — '사이트 접속(페이지)' 문제와 '회차 이미지' 문제를 분리한다. */
enum class ViewerErrorScope {
    /** 만화·소설 페이지(사이트 접속) 단계. */
    SITE_CONNECTION,

    /** 회차 이미지 다운로드 단계. */
    CHAPTER_IMAGE
}

/** [viewerError]를 품은 기존 예외([com.kkabi.comicviewer.core.ComicExtractException] 등)를 분류기가 그대로 읽게 하는 계약. */
interface ClassifiedError {
    val viewerError: ViewerError
}

/**
 * 분류된 오류 하나.
 *
 * @property category 원인 분류(P0-2).
 * @property retryable 지금 다시 시도해 볼 가치가 있는지(같은 요청을 나중에 다시 보낼 수 있음).
 * @property suggestedWaitMs 다시 시도하기 전에 쉬면 좋은 시간(밀리초). 재시도할 수 없으면 null.
 *   429의 `Retry-After`가 있으면 그 값을(최대 [RetryPolicy.maxSuggestedWaitMs]로 제한), 없으면 지수 백오프 값을 쓴다.
 * @property safeSummary 민감 정보가 가려진 짧은 진단 요약(호스트·HTTP 상태만). 로그·화면 보조 문구에 쓸 수 있다.
 * @property causeCode 기계가 읽는 짧은 이유(`HTTP_429`·`DNS`·`CAPTCHA`·`NO_IMAGES` 등).
 * @property httpStatus HTTP 응답 상태(알 수 없으면 null).
 * @property scope 사이트 접속 문제인지 회차 이미지 문제인지.
 * @property host 요청한 호스트(가려진 값. 없으면 null).
 */
data class ViewerError(
    val category: ViewerErrorCategory,
    val retryable: Boolean,
    val suggestedWaitMs: Long?,
    val safeSummary: String,
    val causeCode: String? = null,
    val httpStatus: Int? = null,
    val scope: ViewerErrorScope = ViewerErrorScope.SITE_CONNECTION,
    val host: String? = null
) {

    /** 차단·제한 또는 로그인/캡차처럼 사람이 브라우저에서 확인해야 할 수 있는 상태인지. */
    val isBlocked: Boolean
        get() = category == ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED ||
            category == ViewerErrorCategory.AUTH_OR_CAPTCHA

    /** 「브라우저로 열기」 같은 부가 행동이 도움이 되는 오류인지(403·Cloudflare·캡차·로그인). */
    val suggestsBrowser: Boolean
        get() = category == ViewerErrorCategory.AUTH_OR_CAPTCHA ||
            (category == ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED &&
                (httpStatus == 403 || causeCode == "CLOUDFLARE" || causeCode == "DDOS_GUARD"))
}

/**
 * 오류 요약·로그에서 민감한 값을 가린다.
 *
 * - 주소는 스킴과 **호스트만** 남긴다(경로·쿼리·조각·`user:pass@` 제거).
 * - `Authorization: Bearer …`, `token=…`, `api_key=…`, `fc-…`/`sk-…`/`ghp_…` 같은 토큰을 `***`로 바꾼다.
 * - 오래된 임의 문자열(24자 이상·숫자 포함)도 토큰으로 보고 가린다.
 */
object ErrorSanitizer {

    private const val MAX_HOST_CHARS = 253
    private const val MAX_SUMMARY_CHARS = 180
    private const val MAX_MASKED_TEXT_CHARS = 500

    private val NON_HTTP_PREFIXES = listOf(
        "ftp:", "file:", "javascript:", "data:", "mailto:", "tel:", "content:", "blob:", "ws:", "wss:", "about:"
    )

    private val URL_IN_TEXT = Regex("""(?i)\bhttps?://[^\s<>"')\]]+""")
    private val AUTH_HEADER = Regex("""(?i)\b(authorization|proxy-authorization)\s*[:=]\s*(?:(?:bearer|basic)\s+)?[^\s,;]+""")
    private val AUTH_SCHEME = Regex("""(?i)\b(bearer|basic)\s+[A-Za-z0-9._~+/=-]{4,}""")
    private val KEY_VALUE = Regex(
        """(?i)\b(token|access_token|refresh_token|api[_-]?key|apikey|secret|password|passwd|pw|auth|sessionid|session|signature|sig|ticket|hash|key|code)\s*[=:]\s*([^&\s,;"'<>]+)"""
    )
    private val TOKEN_PREFIX = Regex("""\b(?:fc|sk|pk|gh[pousr])[-_][A-Za-z0-9_-]{8,}\b""")
    private val LONG_OPAQUE = Regex("""\b[A-Za-z0-9_-]{24,}\b""")

    /** 주소에서 호스트만 꺼낸다. 잘못된 주소·http(s)가 아닌 스킴·빈 값은 null. */
    fun safeHost(rawUrl: String?): String? {
        val raw = rawUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val lower = raw.lowercase()
        if (NON_HTTP_PREFIXES.any { lower.startsWith(it) }) return null
        val schemeEnd = raw.indexOf("://")
        val withScheme = if (schemeEnd > 0) {
            val scheme = raw.substring(0, schemeEnd).lowercase()
            if (scheme != "http" && scheme != "https") return null
            raw
        } else {
            "https://$raw"
        }
        val parsed = withScheme.toHttpUrlOrNull() ?: return null
        return cleanHost(parsed.host)
    }

    /** 주소를 스킴과 호스트만 남기고 가린다(`https://example.com`). 해석할 수 없으면 null. */
    fun safeUrl(rawUrl: String?): String? {
        val raw = rawUrl?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val schemeEnd = raw.indexOf("://")
        if (schemeEnd <= 0) return null
        val scheme = raw.substring(0, schemeEnd).lowercase()
        if (scheme != "http" && scheme != "https") return null
        val host = safeHost(raw) ?: return null
        return "$scheme://$host"
    }

    /** 자유 문자열(오류 메시지·헤더 등)에서 토큰·비밀값·주소의 민감 부분을 가린다. */
    fun maskSecrets(text: String?): String {
        if (text.isNullOrEmpty()) return ""
        var out = URL_IN_TEXT.replace(text) { match -> safeUrl(match.value.trimEnd('.', ',', ';', ')', ']')) ?: "[주소 숨김]" }
        out = AUTH_HEADER.replace(out) { "${it.groupValues[1]}: ***" }
        out = AUTH_SCHEME.replace(out) { "${it.groupValues[1]} ***" }
        out = KEY_VALUE.replace(out) { "${it.groupValues[1]}=***" }
        out = TOKEN_PREFIX.replace(out, "***")
        out = LONG_OPAQUE.replace(out) { match -> if (looksOpaque(match.value)) "***" else match.value }
        return out.take(MAX_MASKED_TEXT_CHARS)
    }

    /** 원인별 짧은 진단 요약. 호스트와 HTTP 상태만 붙고 경로·쿼리·키는 붙지 않는다. */
    fun safeSummary(
        category: ViewerErrorCategory,
        httpStatus: Int? = null,
        host: String? = null
    ): String {
        val label = when (category) {
            ViewerErrorCategory.CONNECTION_FAILED -> "사이트에 연결하지 못했어요"
            ViewerErrorCategory.TIMEOUT -> "응답 시간이 초과됐어요"
            ViewerErrorCategory.RATE_LIMITED_OR_BLOCKED -> "요청이 제한됐거나 사이트가 차단했어요"
            ViewerErrorCategory.AUTH_OR_CAPTCHA -> "로그인 또는 사람 확인이 필요해요"
            ViewerErrorCategory.UNSUPPORTED_SITE -> "지원하지 않는 사이트예요"
            ViewerErrorCategory.SERVER_ERROR -> "사이트 서버가 잠시 응답하지 못해요"
            ViewerErrorCategory.PARSE_OR_EMPTY -> "페이지에서 내용을 찾지 못했어요"
            ViewerErrorCategory.NOT_FOUND -> "페이지를 찾지 못했어요"
            ViewerErrorCategory.UNKNOWN -> "알 수 없는 오류가 났어요"
        }
        val status = if (httpStatus != null && httpStatus in 100..599) " (HTTP $httpStatus)" else ""
        val where = cleanHost(host)?.let { " · $it" }.orEmpty()
        return (label + status + where).take(MAX_SUMMARY_CHARS)
    }

    private fun cleanHost(rawHost: String?): String? {
        val value = rawHost?.trim()?.lowercase()?.trimEnd('.') ?: return null
        if (value.isEmpty() || value.length > MAX_HOST_CHARS) return null
        if (value.any { it == '/' || it == '?' || it == '#' || it == '@' || it == ':' || it.isWhitespace() }) return null
        if (!value.all { it.isLetterOrDigit() || it == '.' || it == '-' || it == '_' }) return null
        if (value.startsWith('.') || value.contains("..")) return null
        if (value.split('.').any { label -> TOKEN_PREFIX.matches(label) || (label.length >= 24 && looksOpaque(label)) }) {
            return null
        }
        return value
    }

    private fun looksOpaque(value: String): Boolean {
        val hasDigit = value.any { it.isDigit() }
        val hasLetter = value.any { it.isLetter() }
        val hasSymbol = value.any { it == '-' || it == '_' }
        return value.length >= 24 && hasDigit && (hasLetter || hasSymbol)
    }
}
