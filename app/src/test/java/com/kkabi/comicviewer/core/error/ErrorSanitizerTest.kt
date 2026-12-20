package com.kkabi.comicviewer.core.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0-2 — [ErrorSanitizer]가 주소의 경로·쿼리·사용자 정보와 토큰/API 키를 가리는지 검증한다. */
class ErrorSanitizerTest {

    @Test
    fun `safeHost는 호스트만 남기고 경로·쿼리·사용자 정보를 버린다`() {
        val host = ErrorSanitizer.safeHost(
            "https://user:pass@Example.COM:8443/secret-path/123?token=SECRET&api_key=KEY123#frag"
        )

        assertEquals("example.com", host)
        val text = host.orEmpty()
        assertFalse(text.contains("pass"))
        assertFalse(text.contains("secret"))
        assertFalse(text.contains("SECRET"))
        assertFalse(text.contains("KEY123"))
        assertFalse(text.contains("8443"))
    }

    @Test
    fun `safeHost는 스킴이 없는 주소와 IP 주소도 읽는다`() {
        assertEquals("example.com", ErrorSanitizer.safeHost("example.com/a/b?x=1"))
        assertEquals("127.0.0.1", ErrorSanitizer.safeHost("http://127.0.0.1:8080/comic/1"))
        assertEquals("marumaru118.com", ErrorSanitizer.safeHost("https://marumaru118.com./novel/1"))
    }

    @Test
    fun `safeHost는 비어 있거나 http(s)가 아닌 주소는 null이다`() {
        assertNull(ErrorSanitizer.safeHost(null))
        assertNull(ErrorSanitizer.safeHost(""))
        assertNull(ErrorSanitizer.safeHost("   "))
        assertNull(ErrorSanitizer.safeHost("javascript:alert(1)"))
        assertNull(ErrorSanitizer.safeHost("ftp://example.com/secret"))
        assertNull(ErrorSanitizer.safeHost("file:///etc/passwd"))
        assertNull(ErrorSanitizer.safeHost("data:text/plain,hello"))
        assertNull(ErrorSanitizer.safeHost("not a url at all"))
    }

    @Test
    fun `safeHost는 키처럼 생긴 호스트 라벨은 쓰지 않는다`() {
        assertNull(ErrorSanitizer.safeHost("https://fc-SECRETTOKEN12345.example.com/path"))
        assertNull(ErrorSanitizer.safeHost("https://AbCdEf1234567890AbCdEf1234567890.example.com/path"))
    }

    @Test
    fun `safeUrl은 스킴과 호스트만 남긴다`() {
        assertEquals(
            "https://example.com",
            ErrorSanitizer.safeUrl("https://user:pass@example.com/secret?token=abc#frag")
        )
        assertNull(ErrorSanitizer.safeUrl("ftp://example.com/x"))
        assertNull(ErrorSanitizer.safeUrl("example.com/x"))
        assertNull(ErrorSanitizer.safeUrl(null))
    }

    @Test
    fun `maskSecrets는 Authorization과 토큰과 API 키를 가린다`() {
        val text = "Authorization: Bearer abcdef1234567890 token=SECRET123 api_key=FC_KEY_999 " +
            "fc-abcdef123456 sk-abcdefgh12345 ghp_abcdefghijklmnop " +
            "https://example.com/private/path?token=URLSECRET"

        val masked = ErrorSanitizer.maskSecrets(text)

        assertFalse("Bearer 값이 남으면 안 돼요: $masked", masked.contains("abcdef1234567890"))
        assertFalse(masked.contains("SECRET123"))
        assertFalse(masked.contains("FC_KEY_999"))
        assertFalse(masked.contains("fc-abcdef123456"))
        assertFalse(masked.contains("sk-abcdefgh12345"))
        assertFalse(masked.contains("ghp_abcdefghijklmnop"))
        assertFalse(masked.contains("URLSECRET"))
        assertFalse(masked.contains("/private/path"))
        assertTrue("주소의 호스트는 남아야 해요: $masked", masked.contains("example.com"))
        assertTrue(masked.contains("***"))
    }

    @Test
    fun `maskSecrets는 긴 임의 토큰을 가리고 보통 문장은 그대로 둔다`() {
        val masked = ErrorSanitizer.maskSecrets("key is AbCdEf1234567890AbCdEf1234567890 and 연결이 끊겼어요.")
        assertFalse(masked.contains("AbCdEf1234567890AbCdEf1234567890"))
        assertTrue(masked.contains("연결이 끊겼어요."))
    }

    @Test
    fun `safeSummary는 경로·쿼리·사용자 정보·키 없이 호스트와 HTTP 상태만 붙인다`() {
        val error = ErrorClassifier.classifyHttp(
            statusCode = 429,
            url = "https://user:pass@api.example.com/secret-path/123?token=TOPSECRET&api_key=KEY999",
            retryAfterMillis = 0L,
            retryPolicy = RetryPolicy.viewer()
        )

        val summary = error.safeSummary
        assertEquals("api.example.com", error.host)
        assertTrue("HTTP 상태가 있어야 해요: $summary", summary.contains("429"))
        assertTrue("호스트가 있어야 해요: $summary", summary.contains("example.com"))
        assertFalse(summary.contains("pass"))
        assertFalse(summary.contains("secret-path"))
        assertFalse(summary.contains("TOPSECRET"))
        assertFalse(summary.contains("KEY999"))
    }

    @Test
    fun `safeSummary는 호스트로 키가 들어오면 그 호스트를 빼고 요약한다`() {
        val summary = ErrorSanitizer.safeSummary(
            ViewerErrorCategory.TIMEOUT,
            httpStatus = null,
            host = "fc-SECRETTOKEN12345.example.com"
        )
        assertFalse(summary.contains("SECRETTOKEN"))
        assertTrue(summary.contains("시간이 초과"))
    }

    @Test
    fun `safeSummary는 모든 분류에 비어 있지 않은 한국어 문장이 있다`() {
        for (category in ViewerErrorCategory.values()) {
            val summary = ErrorSanitizer.safeSummary(category, httpStatus = 503, host = "example.com")
            assertTrue("빈 요약: $category", summary.isNotBlank())
            assertTrue("호스트가 빠짐: $summary", summary.contains("example.com"))
            assertTrue("길이 제한", summary.length <= 180)
        }
    }
}
