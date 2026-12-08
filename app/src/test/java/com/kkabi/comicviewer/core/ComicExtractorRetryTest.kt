package com.kkabi.comicviewer.core

import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * [ComicExtractor.extract]의 재시도 규칙 검증.
 *
 * - 연결·읽기 오류와 HTTP 502/503/504는 잠깐 쉬었다 다시 부른다(최대 2회).
 * - 4xx는 다시 불러도 달라지지 않으므로 한 번에 끝낸다.
 */
class ComicExtractorRetryTest {

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun extractor(): ComicExtractor = ComicExtractor(
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    )

    @Test
    fun `503은 두 번 다시 시도한 뒤 성공한다`() {
        server.pageFailures.set(2)
        server.pageHtml = LocalHttpServer.DEFAULT_PAGE

        val chapter = extractor().extract("${server.baseUrl}/comic/1")

        assertEquals(2, chapter.pageCount)
        assertEquals("1화 원본", chapter.title)
        // 처음 1번 + 재시도 2번
        assertEquals(3, server.requestsTo("/comic/1").size)
    }

    @Test
    fun `503이 계속되면 세 번 시도하고 ComicExtractException을 던진다`() {
        server.pageFailures.set(10)

        val error = assertThrows(ComicExtractException::class.java) {
            extractor().extract("${server.baseUrl}/comic/1")
        }

        assertTrue("사용자에게 보여 줄 문장이어야 해요: ${error.message}", error.message.orEmpty().contains("503"))
        assertEquals(3, server.requestsTo("/comic/1").size)
    }

    @Test
    fun `404는 다시 시도하지 않고 곧바로 실패한다`() {
        val error = assertThrows(ComicExtractException::class.java) {
            extractor().extract("${server.baseUrl}/missing")
        }

        assertTrue("사용자에게 보여 줄 문장이어야 해요: ${error.message}", error.message.orEmpty().contains("404"))
        assertEquals(1, server.requestsTo("/missing").size)
    }

    @Test
    fun `기본 클라이언트는 시간 제한과 재시도 설정을 갖는다`() {
        val client = ComicExtractor.defaultClient()
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(20_000, client.readTimeoutMillis)
        assertEquals(25_000, client.callTimeoutMillis)
        assertTrue(client.retryOnConnectionFailure)
    }
}
