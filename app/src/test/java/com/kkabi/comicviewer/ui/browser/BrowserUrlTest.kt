package com.kkabi.comicviewer.ui.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 작은 브라우저의 주소 규칙 검증.
 *
 * 스킴이 없으면 https를 붙이고, http·https만 열며, `intent:`·`market:`·`tel:` 같은 스킴은 막는다.
 */
class BrowserUrlTest {

    @Test
    fun `스킴이 없으면 https를 붙인다`() {
        assertEquals(
            BrowserUrlResult.Ok("https://example.com/episode/12"),
            BrowserUrl.normalize("example.com/episode/12")
        )
        assertEquals(
            BrowserUrlResult.Ok("https://example.com"),
            BrowserUrl.normalize("  example.com  ")
        )
    }

    @Test
    fun `http와 https는 그대로 연다`() {
        assertEquals(
            BrowserUrlResult.Ok("https://example.com/a?b=1"),
            BrowserUrl.normalize("https://example.com/a?b=1")
        )
        assertEquals(
            BrowserUrlResult.Ok("http://example.com/a"),
            BrowserUrl.normalize("http://example.com/a")
        )
        // 스킴 대문자도 소문자로 맞춘다.
        assertEquals(
            BrowserUrlResult.Ok("https://example.com/a"),
            BrowserUrl.normalize("HTTPS://example.com/a")
        )
    }

    @Test
    fun `http와 https가 아닌 스킴은 막는다`() {
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("intent://scan/#Intent;scheme=zxing;end"))
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("market://details?id=com.example"))
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("tel:010-0000-0000"))
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("javascript:alert(1)"))
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("file:///sdcard/secret.txt"))
        assertEquals(BrowserUrlResult.BlockedScheme, BrowserUrl.normalize("data:text/html,<h1>hi</h1>"))
    }

    @Test
    fun `비었거나 주소 모양이 아니면 열지 않는다`() {
        assertEquals(BrowserUrlResult.Empty, BrowserUrl.normalize(""))
        assertEquals(BrowserUrlResult.Empty, BrowserUrl.normalize("   "))
        assertEquals(BrowserUrlResult.Invalid, BrowserUrl.normalize("example"))
        assertEquals(BrowserUrlResult.Invalid, BrowserUrl.normalize("example .com/a"))
        assertEquals(BrowserUrlResult.Invalid, BrowserUrl.normalize("https://"))
    }

    @Test
    fun `WebView 안에서는 http와 https만 연다`() {
        assertTrue(BrowserUrl.isAllowed("https://example.com"))
        assertTrue(BrowserUrl.isAllowed("http://example.com/a"))
        assertFalse(BrowserUrl.isAllowed("intent://x"))
        assertFalse(BrowserUrl.isAllowed("market://details?id=1"))
        assertFalse(BrowserUrl.isAllowed("javascript:alert(1)"))
        assertFalse(BrowserUrl.isAllowed("about:blank"))
        assertFalse(BrowserUrl.isAllowed(null))
        assertFalse(BrowserUrl.isAllowed(""))
    }

    @Test
    fun `주소에서 사이트 이름만 뽑는다`() {
        assertEquals("example.com", BrowserUrl.hostOf("https://example.com/a/b"))
        assertEquals("", BrowserUrl.hostOf("not a url"))
        assertEquals("", BrowserUrl.hostOf(null))
    }
}
