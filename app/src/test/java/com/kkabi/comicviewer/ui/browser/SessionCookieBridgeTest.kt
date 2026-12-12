package com.kkabi.comicviewer.ui.browser

import com.kkabi.comicviewer.core.download.CookieBridge
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 브라우저 세션 → 다운로드 엔진 연결([SessionCookieBridge])의 규칙.
 *
 * 실제 앱은 `CookieManager`와 `WebSettings.getDefaultUserAgent`를 넘기지만, 이 클래스는 람다로
 * 값을 받으므로 안드로이드 없이 JVM에서 그대로 확인한다(호스트 다듬기·빈 값 처리·예외 방어).
 */
class SessionCookieBridgeTest {

    private fun bridge(
        cookie: (String) -> String? = { null },
        userAgent: (String) -> String? = { null }
    ): CookieBridge = SessionCookieBridge(cookieReader = cookie, userAgentProvider = userAgent)

    @Test
    fun `호스트별 쿠키를 그대로 넘긴다`() {
        val cookies = mapOf("example.com" to "sid=abc; theme=dark")
        val bridge = bridge(cookie = { host -> cookies[host] })

        assertEquals("sid=abc; theme=dark", bridge.cookieFor("example.com"))
        assertNull(bridge.cookieFor("other.com"))
    }

    @Test
    fun `호스트는 공백과 대문자를 없애 조회한다`() {
        val asked = ArrayList<String>()
        val bridge = bridge(cookie = { host ->
            asked.add(host)
            "sid=abc"
        })

        bridge.cookieFor("  Example.COM ")

        assertEquals(listOf("example.com"), asked)
        assertNull(bridge.cookieFor("   "))
    }

    @Test
    fun `쿠키가 비어 있으면 헤더를 만들지 않는다`() {
        for (raw in listOf(null, "", "   ", "; ;")) {
            val bridge = bridge(cookie = { raw })
            assertNull(raw.toString(), bridge.cookieFor("example.com"))
        }
    }

    @Test
    fun `이름 없는 조각은 버리고 나머지를 a=b 꼴로 잇는다`() {
        val bridge = bridge(cookie = { "  sid=abc ;;broken; theme = dark " })

        assertEquals("sid=abc; theme = dark", bridge.cookieFor("example.com"))
    }

    @Test
    fun `쿠키를 읽다 실패해도 다운로드를 막지 않는다`() {
        val bridge = bridge(cookie = { throw IllegalStateException("WebView가 없어요") })

        // 예외를 밖으로 던지면 이미지 한 장이 통째로 실패한다 — 익명 요청으로 넘어간다.
        assertNull(bridge.cookieFor("example.com"))
    }

    @Test
    fun `User-Agent는 비어 있으면 null이라 엔진 기본값을 쓴다`() {
        val bridge = bridge(userAgent = { host -> if (host == "example.com") "  Mozilla/5.0  " else "   " })

        assertEquals("Mozilla/5.0", bridge.userAgentFor("example.com"))
        assertNull(bridge.userAgentFor("other.com"))
    }

    @Test
    fun `User-Agent를 읽다 실패해도 다운로드를 막지 않는다`() {
        val bridge = bridge(userAgent = { throw IllegalStateException("WebView가 없어요") })

        assertNull(bridge.userAgentFor("example.com"))
    }
}
