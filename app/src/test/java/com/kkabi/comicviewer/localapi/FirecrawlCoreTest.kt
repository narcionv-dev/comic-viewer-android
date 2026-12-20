package com.kkabi.comicviewer.localapi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * FirecrawlCore(1.0.82 기준선) 검증.
 * 가짜 [FirecrawlCore.Transport]로 네트워크 없이 키 검사·상태 분류·이미지 추출·안전 주소를 확인한다.
 *
 * 주의: `debugUnitTest`의 `org.json`은 안드로이드 껍데기(Stub)라 `new JSONObject()`가 예외를 던진다.
 * 그래서 유효 키로 요청 본문(JSONObject)을 만드는 경로(HTTP 401/402/429/200 분류·HTML 이미지 추출)는
 * 이 JVM 단위 테스트에서 실행할 수 없다(기존 `NovelJson`이 org.json을 피하는 것과 같은 이유).
 * 여기서는 JSON을 타지 않는 키 검사·안전 주소·이미지 필터·크기 판독과, 키가 없거나 틀려 요청 전에
 * 끝나는 경로를 고정한다. 200 응답 파싱·이미지 추출은 1.0.82 APK/실기기에서 확인한다.
 */
class FirecrawlCoreTest {

    private class FakeTransport : FirecrawlCore.Transport {
        var calls = 0
        override fun post(url: String, auth: String, body: String): FirecrawlCore.Response {
            calls++
            return FirecrawlCore.Response(200, "{}")
        }
    }

    @Test
    fun `키 형식은 8~256자의 영문 숫자 밑줄 하이픈만 받는다`() {
        assertTrue(FirecrawlCore.validKey("abcdefgh"))
        assertTrue(FirecrawlCore.validKey("fc_test_key_12345678"))
        assertTrue(FirecrawlCore.validKey("A".repeat(256)))
        assertFalse(FirecrawlCore.validKey(null))
        assertFalse(FirecrawlCore.validKey(""))
        assertFalse(FirecrawlCore.validKey("short"))
        assertFalse(FirecrawlCore.validKey("has space 123"))
        assertFalse(FirecrawlCore.validKey("key.with.dot"))
        assertFalse(FirecrawlCore.validKey("A".repeat(257)))
    }

    @Test
    fun `빈 키와 잘못된 키는 요청하지 않고 MISSING_KEY와 BAD_KEY로 끝낸다`() {
        val transport = FakeTransport()

        val missing = FirecrawlCore.scrape("", "https://cookmana.com/episode/1", transport)
        assertEquals(FirecrawlCore.Error.MISSING_KEY, missing.error)
        assertTrue(missing.images.isEmpty())

        val bad = FirecrawlCore.scrape("bad key!", "https://cookmana.com/episode/1", transport)
        assertEquals(FirecrawlCore.Error.BAD_KEY, bad.error)
        assertTrue(bad.images.isEmpty())

        assertEquals(0, transport.calls)
    }

    @Test
    fun `safeUrl은 HTTPS 공개 주소만 허용하고 로컬·포트·조각·사용자정보를 막는다`() {
        val base = "https://cookmana.com/episode/123"
        assertEquals("https://cookmana.com/img/1.jpg", FirecrawlCore.safeUrl("/img/1.jpg", base))
        assertEquals("https://cdn.example.com/a.jpg", FirecrawlCore.safeUrl("https://cdn.example.com/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl("http://cdn.example.com/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl("https://localhost/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl("https://img.local/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl("https://cdn.example.com:8443/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl("https://cdn.example.com/a.jpg#frag", base))
        assertNull(FirecrawlCore.safeUrl("https://user:pass@cdn.example.com/a.jpg", base))
        assertNull(FirecrawlCore.safeUrl(null, base))
        assertNull(FirecrawlCore.safeUrl("https://cdn.example.com/" + "a".repeat(4096), base))
        assertNull(FirecrawlCore.safeUrl("/img/1.jpg", "http://cookmana.com/episode/123"))
    }

    @Test
    fun `unwanted는 로고 아이콘 광고 추적 픽셀 같은 이미지를 거른다`() {
        assertTrue(FirecrawlCore.unwanted("https://cdn.example.com/logo.png"))
        assertTrue(FirecrawlCore.unwanted("https://cdn.example.com/avatar/1.jpg"))
        assertTrue(FirecrawlCore.unwanted("https://cdn.example.com/comment/1.jpg"))
        assertTrue(FirecrawlCore.unwanted("https://cdn.example.com/pixel.gif"))
        assertTrue(FirecrawlCore.unwanted("https://cdn.example.com/sprite.png"))
        assertFalse(FirecrawlCore.unwanted("https://cdn.example.com/episode/001.jpg"))
        assertFalse(FirecrawlCore.unwanted(null))
    }

    @Test
    fun `dimension은 숫자만 읽고 없으면 0이다`() {
        assertEquals(200, FirecrawlCore.dimension("200"))
        assertEquals(200, FirecrawlCore.dimension("200px"))
        assertEquals(100, FirecrawlCore.dimension("100%"))
        assertEquals(0, FirecrawlCore.dimension("auto"))
        assertEquals(0, FirecrawlCore.dimension(""))
    }
}
