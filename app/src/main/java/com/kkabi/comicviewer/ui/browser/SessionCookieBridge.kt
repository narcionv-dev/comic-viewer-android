package com.kkabi.comicviewer.ui.browser

import com.kkabi.comicviewer.core.download.CookieBridge

/**
 * 브라우저(WebView)가 이미 통과한 세션을 다운로드 엔진에 넘기는 [CookieBridge].
 *
 * 코어의 다운로드 엔진은 WebView도 Activity도 모른다. 이 클래스는 엔진이 요청마다 부르는
 * [cookieFor]·[userAgentFor]에 **문자열만** 돌려준다. 값을 읽는 방법은 람다로 받으므로
 * Activity·WebView를 필드로 들고 있지 않다(화면이 사라져도 붙잡는 것이 없다).
 *
 * 실제 앱은 [DownloadSession.install]이 `CookieManager.getInstance()`와
 * `WebSettings.getDefaultUserAgent(applicationContext)`를 넘겨 만든다.
 * 단위 테스트에서는 가짜 람다를 넣어 같은 규칙을 그대로 확인한다.
 */
class SessionCookieBridge(
    private val cookieReader: (host: String) -> String?,
    private val userAgentProvider: (host: String) -> String?
) : CookieBridge {

    /** [host]의 `Cookie` 헤더 값(`a=b; c=d`). 쿠키가 없거나 읽지 못하면 null(익명 요청). */
    override fun cookieFor(host: String): String? {
        val key = normalizeHost(host) ?: return null
        val raw = runCatching { cookieReader(key) }.getOrNull()
        return normalizeCookieHeader(raw)
    }

    /** [host]에 보낼 User-Agent. 비어 있으면 null(엔진 기본값). */
    override fun userAgentFor(host: String): String? {
        val key = normalizeHost(host) ?: return null
        return runCatching { userAgentProvider(key) }.getOrNull()?.trim()?.takeIf { it.isNotEmpty() }
    }
}

/**
 * 호스트 이름을 다듬는다(`" Example.COM "` → `"example.com"`). 비어 있으면 null.
 *
 * `CookieManager.getCookie("https://$host")`에 그대로 넣을 수 있게 공백·대문자를 없앤다.
 */
internal fun normalizeHost(raw: String?): String? =
    raw?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

/**
 * `CookieManager.getCookie`가 돌려준 값을 `a=b; c=d` 꼴로 다듬는다.
 *
 * 쿠키가 없으면 빈 문자열이나 null이 오므로 null로 맞춘다. `=`가 없는 조각은 버린다
 * (헤더에 그대로 넣으면 요청이 깨질 수 있다).
 */
internal fun normalizeCookieHeader(raw: String?): String? =
    raw?.split(';')
        ?.map { it.trim() }
        ?.filter { it.isNotEmpty() && it.contains('=') }
        ?.joinToString("; ")
        ?.takeIf { it.isNotEmpty() }
