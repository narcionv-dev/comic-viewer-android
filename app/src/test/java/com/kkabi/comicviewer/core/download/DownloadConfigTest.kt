package com.kkabi.comicviewer.core.download

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 다운로드 설정(동시성·속도)과 브라우저 세션 통로 검증.
 *
 * 키 이름·범위는 까바의 설정 UI가 그대로 쓰므로 여기서 고정한다.
 */
class DownloadConfigTest {

    @Test
    fun `기본값은 전역 8 호스트 4 속도 제한 없음이다`() {
        val config = DownloadConfig.DEFAULT

        assertEquals(8, config.globalConcurrency)
        assertEquals(4, config.hostConcurrency)
        assertEquals(0.0, config.hostRequestsPerSecond, 0.0001)
        assertEquals(0L, config.hostIntervalMillis())
    }

    @Test
    fun `범위를 벗어난 값은 잘라 낸다`() {
        val high = DownloadConfig(globalConcurrency = 99, hostConcurrency = 99, hostRequestsPerSecond = 99.0).normalized()
        assertEquals(DownloadConfig.MAX_GLOBAL_CONCURRENCY, high.globalConcurrency)
        assertEquals(DownloadConfig.MAX_HOST_CONCURRENCY, high.hostConcurrency)
        assertEquals(DownloadConfig.MAX_HOST_REQUESTS_PER_SECOND, high.hostRequestsPerSecond, 0.0001)

        val low = DownloadConfig(globalConcurrency = 0, hostConcurrency = 0, hostRequestsPerSecond = -3.0).normalized()
        assertEquals(DownloadConfig.MIN_GLOBAL_CONCURRENCY, low.globalConcurrency)
        assertEquals(DownloadConfig.MIN_HOST_CONCURRENCY, low.hostConcurrency)
        assertEquals(0.0, low.hostRequestsPerSecond, 0.0001)
    }

    @Test
    fun `설정 키와 기본값이 문서와 같다`() {
        assertEquals("kkabi_download", DownloadSettingsStore.PREFS_NAME)
        assertEquals("download_global_concurrency", DownloadSettingsStore.KEY_GLOBAL_CONCURRENCY)
        assertEquals("download_host_concurrency", DownloadSettingsStore.KEY_HOST_CONCURRENCY)
        assertEquals("download_host_per_second", DownloadSettingsStore.KEY_HOST_PER_SECOND)

        assertEquals(1, DownloadConfig.MIN_GLOBAL_CONCURRENCY)
        assertEquals(8, DownloadConfig.MAX_GLOBAL_CONCURRENCY)
        assertEquals(1, DownloadConfig.MIN_HOST_CONCURRENCY)
        assertEquals(4, DownloadConfig.MAX_HOST_CONCURRENCY)
        assertEquals(20.0, DownloadConfig.MAX_HOST_REQUESTS_PER_SECOND, 0.0001)
    }

    @Test
    fun `초당 요청 수를 최소 간격으로 바꾼다`() {
        assertEquals(250L, DownloadConfig(hostRequestsPerSecond = 4.0).hostIntervalMillis())
        assertEquals(1000L, DownloadConfig(hostRequestsPerSecond = 1.0).hostIntervalMillis())
        assertEquals(0L, DownloadConfig(hostRequestsPerSecond = 0.0).hostIntervalMillis())
    }

    @Test
    fun `메모리 설정은 바꾼 값을 공급자에게 알린다`() {
        var saved: DownloadConfig? = null
        val mutable = MutableDownloadConfig(DownloadConfig.DEFAULT) { saved = it }

        assertEquals(8, mutable.current().globalConcurrency)

        val updated = mutable.update(globalConcurrency = 4, hostConcurrency = 2)
        assertEquals(4, updated.globalConcurrency)
        assertEquals(2, updated.hostConcurrency)
        assertEquals(4, mutable.current().globalConcurrency)
        assertEquals(updated, saved)

        // null로 넘긴 항목은 그대로 둔다.
        val partial = mutable.update(hostRequestsPerSecond = 2.0)
        assertEquals(4, partial.globalConcurrency)
        assertEquals(2, partial.hostConcurrency)
        assertEquals(2.0, partial.hostRequestsPerSecond, 0.0001)
    }

    @Test
    fun `기본 공급자는 기본 설정을 준다`() {
        assertEquals(DownloadConfig.DEFAULT, DownloadConfigProvider.Default.current())
    }

    // ---------------------------------------------------------------- CookieBridge

    @Test
    fun `빈 브리지는 아무 값도 주지 않는다`() {
        assertNull(CookieBridge.None.cookieFor("example.com"))
        assertNull(CookieBridge.None.userAgentFor("example.com"))
    }

    @Test
    fun `호스트별 쿠키와 하위 도메인을 찾는다`() {
        val bridge = MapCookieBridge(
            cookies = mapOf("example.com" to "sid=1", "other.com" to "sid=2"),
            defaultUserAgent = "UA/1"
        )

        assertEquals("sid=1", bridge.cookieFor("example.com"))
        assertEquals("sid=1", bridge.cookieFor("img.example.com"))
        assertEquals("sid=2", bridge.cookieFor("other.com"))
        assertNull(bridge.cookieFor("unknown.com"))
        assertEquals("UA/1", bridge.userAgentFor("unknown.com"))
    }

    @Test
    fun `바꿀 수 있는 브리지는 넣은 값을 그대로 넘긴다`() {
        val mutable = MutableCookieBridge()
        assertNull(mutable.cookieFor("example.com"))

        mutable.set(MapCookieBridge(cookies = mapOf("example.com" to "sid=9")))
        assertEquals("sid=9", mutable.cookieFor("example.com"))

        mutable.set(null)
        assertNull(mutable.cookieFor("example.com"))
    }

    @Test
    fun `민감한 값은 로그에서 가린다`() {
        assertEquals("***(len=9)", DownloadSecrets.mask("sid=12345"))
        assertEquals("", DownloadSecrets.mask(null))
        assertTrue(DownloadSecrets.maskCookie("sid=secret; theme=dark").contains("sid"))
        assertTrue(!DownloadSecrets.maskCookie("sid=secret; theme=dark").contains("secret"))

        val masked = DownloadSecrets.maskUrl("https://example.com/img/1.jpg?token=abc&v=2")
        assertTrue("쿼리 토큰은 가려야 해요: $masked", !masked.contains("abc"))
        assertTrue("일반 값은 남겨도 돼요: $masked", masked.contains("v=2"))
    }
}
