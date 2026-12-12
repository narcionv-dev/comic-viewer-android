package com.kkabi.comicviewer.core.download

/**
 * 브라우저(WebView)가 이미 통과한 세션을 다운로드 요청에 넘기는 통로.
 *
 * [DownloadEngine]은 WebView도 Activity도 알지 못한다. 화면(까바)이 `CookieManager`에서 읽은 값과
 * 지금 WebView의 User-Agent를 여기에 넣어 주면, 엔진은 호스트별로 그 값을 요청 헤더에 실어 보낸다.
 *
 * ```kotlin
 * // ui 쪽(까바)에서 한 번만 연결하면 된다.
 * val cookies = CookieManager.getInstance()
 * DownloadCenter.get(context).cookieBridge.set(object : CookieBridge {
 *     override fun cookieFor(host: String) = cookies.getCookie("https://$host")
 *     override fun userAgentFor(host: String) = WebSettings.getDefaultUserAgent(context)
 * })
 * ```
 *
 * 캡차를 자동으로 풀지는 않는다. 브라우저에서 **사람이 이미 통과한 세션을 재사용**하는 범위까지다.
 * 세션이 없거나 만료됐으면 엔진은 [DownloadResult.NeedsBrowser]를 돌려준다.
 *
 * 순수 Kotlin 인터페이스라 단위 테스트에서 가짜 구현을 넣을 수 있고, 안드로이드 의존이 없다.
 */
interface CookieBridge {

    /** [host]에 보낼 `Cookie` 헤더 값(`a=b; c=d`). 없으면 null. */
    fun cookieFor(host: String): String?

    /** [host]에 보낼 User-Agent. 없으면 null(엔진 기본값을 쓴다). */
    fun userAgentFor(host: String): String?

    /** 아무 세션도 없는 기본값. */
    object None : CookieBridge {
        override fun cookieFor(host: String): String? = null
        override fun userAgentFor(host: String): String? = null
    }
}

/**
 * 호스트별로 정해 둔 값을 돌려주는 간단한 [CookieBridge]. 테스트와 설정용.
 *
 * 호스트는 정확히 같거나, 등록한 이름의 하위 도메인이면 맞는다(`example.com` → `img.example.com`).
 */
class MapCookieBridge(
    private val cookies: Map<String, String> = emptyMap(),
    private val userAgents: Map<String, String> = emptyMap(),
    private val defaultUserAgent: String? = null
) : CookieBridge {

    override fun cookieFor(host: String): String? = lookup(cookies, host)

    override fun userAgentFor(host: String): String? =
        lookup(userAgents, host) ?: defaultUserAgent

    private fun lookup(values: Map<String, String>, host: String): String? {
        val key = host.trim().lowercase()
        if (key.isEmpty()) return null
        values[key]?.takeIf { it.isNotBlank() }?.let { return it }
        return values.entries
            .firstOrNull { (name, _) -> key.endsWith("." + name.lowercase()) }
            ?.value
            ?.takeIf { it.isNotBlank() }
    }
}

/**
 * 화면(ui)이 나중에 연결할 수 있는 빈 [CookieBridge]. [DownloadCenter]가 하나 만들어 들고 있고,
 * 까바가 `CookieManager` 값을 넣으면 그때부터 모든 다운로드 요청에 실린다.
 *
 * 값을 넣지 않아도 동작한다(익명 요청 — 지금과 같다).
 */
class MutableCookieBridge(initial: CookieBridge = CookieBridge.None) : CookieBridge {

    @Volatile
    private var delegate: CookieBridge = initial

    /** 새 세션 공급자를 끼운다. null이면 익명으로 되돌린다. */
    fun set(bridge: CookieBridge?) {
        delegate = bridge ?: CookieBridge.None
    }

    override fun cookieFor(host: String): String? = delegate.cookieFor(host)

    override fun userAgentFor(host: String): String? = delegate.userAgentFor(host)
}
