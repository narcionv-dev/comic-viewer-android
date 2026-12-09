package com.kkabi.comicviewer.ui.browser

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/**
 * 작은 브라우저의 주소 입력을 다룬 결과.
 *
 * [Ok]만 실제로 페이지를 연다. 나머지는 화면에 안내 문구를 보여 주고 아무 것도 열지 않는다.
 */
sealed interface BrowserUrlResult {
    /** http(s) 절대 주소로 정리됐다. */
    data class Ok(val url: String) : BrowserUrlResult

    /** 아무 것도 입력하지 않았다. */
    data object Empty : BrowserUrlResult

    /** http·https가 아닌 스킴(intent:, market:, tel:, javascript:, file: …)이라 막았다. */
    data object BlockedScheme : BrowserUrlResult

    /** 주소 모양이 아니다. */
    data object Invalid : BrowserUrlResult
}

/**
 * 브라우저 탭의 주소 규칙(안드로이드 API를 쓰지 않는 순수 계산 — [BrowserUrlTest]로 고정).
 *
 * - 스킴이 없으면 `https://`를 붙인다(`example.com/episode/12` → `https://example.com/episode/12`)
 * - `http`·`https`만 연다. `intent:`·`market:`·`tel:`·`javascript:`·`file:` 같은 스킴은 막는다
 *   (외부 앱을 저절로 실행하거나 기기 파일을 읽지 않게).
 * - 호스트가 없거나 점·IP 없이 한 단어뿐이면 주소로 보지 않는다.
 */
object BrowserUrl {

    private val SCHEME = Regex("""^([a-zA-Z][a-zA-Z0-9+.\-]*):""")
    private val IPV4 = Regex("""^\d{1,3}(\.\d{1,3}){3}$""")

    /** 사용자가 넣은 주소를 정리한다. */
    fun normalize(raw: String): BrowserUrlResult {
        val text = raw.trim()
        if (text.isEmpty()) return BrowserUrlResult.Empty
        if (text.any { it.isWhitespace() }) return BrowserUrlResult.Invalid

        val scheme = SCHEME.find(text)?.groupValues?.get(1)?.lowercase()
        if (scheme != null && scheme !in ALLOWED_SCHEMES) return BrowserUrlResult.BlockedScheme

        val candidate = if (scheme == null) "https://$text" else text
        val parsed = candidate.toHttpUrlOrNull() ?: return BrowserUrlResult.Invalid
        val host = parsed.host
        val looksLikeHost = host == "localhost" || host.contains('.') || IPV4.matches(host)
        if (host.isBlank() || !looksLikeHost) return BrowserUrlResult.Invalid

        // http/https를 소문자로 맞춘다(나머지 경로·쿼리는 그대로 둔다).
        val normalized = if (scheme != null) {
            scheme + candidate.substring(scheme.length)
        } else {
            candidate
        }
        return BrowserUrlResult.Ok(normalized)
    }

    /** WebView 안에서 열어도 되는 주소인지. http·https만 true다. */
    fun isAllowed(url: String?): Boolean {
        val text = url?.trim().orEmpty()
        if (text.isEmpty()) return false
        val scheme = SCHEME.find(text)?.groupValues?.get(1)?.lowercase() ?: return false
        return scheme in ALLOWED_SCHEMES
    }

    /** 주소에서 사이트 이름만. 주소가 아니면 빈 문자열. */
    fun hostOf(url: String?): String {
        val text = url?.trim().orEmpty()
        if (text.isEmpty()) return ""
        return runCatching { text.toHttpUrlOrNull()?.host ?: "" }.getOrDefault("")
    }

    private val ALLOWED_SCHEMES = setOf("http", "https")
}
