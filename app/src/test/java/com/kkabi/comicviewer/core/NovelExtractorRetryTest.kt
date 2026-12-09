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
 * [NovelExtractor.extract]의 재시도 규칙 검증(만화 [ComicExtractor]와 같은 정책).
 *
 * - 연결·읽기 오류와 HTTP 502/503/504는 잠깐 쉬었다 다시 부른다(최대 2회).
 * - 4xx는 다시 불러도 달라지지 않으므로 한 번에 끝낸다.
 */
class NovelExtractorRetryTest {

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
        server.pageHtml = """
            <html><head><title>1화 시작</title></head>
            <body><div id="novel_text">
              <p>첫 문단입니다. 오래된 저택의 문이 천천히 열렸다.</p>
              <p>둘째 문단입니다. 복도 끝에서 촛불이 흔들렸다.</p>
              <p>셋째 문단입니다. 그는 숨을 죽이고 발소리를 감췄다.</p>
            </div></body></html>
        """.trimIndent()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun extractor(): NovelExtractor = NovelExtractor(
        OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
    )

    @Test
    fun `503은 두 번 다시 시도한 뒤 성공한다`() {
        server.pageFailures.set(2)

        val chapter = extractor().extract("${server.baseUrl}/novel/1")

        assertEquals("1화 시작", chapter.title)
        assertEquals(3, chapter.paragraphs.size)
        // 처음 1번 + 재시도 2번
        assertEquals(3, server.requestsTo("/novel/1").size)
    }

    @Test
    fun `503이 계속되면 세 번 시도하고 NovelExtractException을 던진다`() {
        server.pageFailures.set(10)

        val error = assertThrows(NovelExtractException::class.java) {
            extractor().extract("${server.baseUrl}/novel/1")
        }

        assertTrue("사용자에게 보여 줄 문장이어야 해요: ${error.message}", error.message.orEmpty().contains("503"))
        assertEquals(3, server.requestsTo("/novel/1").size)
    }

    @Test
    fun `404는 다시 시도하지 않고 곧바로 실패한다`() {
        val error = assertThrows(NovelExtractException::class.java) {
            extractor().extract("${server.baseUrl}/missing")
        }

        assertTrue("사용자에게 보여 줄 문장이어야 해요: ${error.message}", error.message.orEmpty().contains("404"))
        assertEquals(1, server.requestsTo("/missing").size)
    }

    @Test
    fun `본문이 없는 페이지는 한 번에 실패한다`() {
        server.pageHtml = "<html><head><title>회차 목록</title></head><body><p>로그인이 필요합니다.</p></body></html>"

        val error = assertThrows(NovelExtractException::class.java) {
            extractor().extract("${server.baseUrl}/novel")
        }

        assertTrue(error.message.orEmpty().contains("본문"))
        assertEquals(1, server.requestsTo("/novel").size)
    }

    @Test
    fun `기본 클라이언트는 시간 제한과 재시도 설정을 갖는다`() {
        val client = NovelExtractor.defaultClient()
        assertEquals(10_000, client.connectTimeoutMillis)
        assertEquals(20_000, client.readTimeoutMillis)
        assertEquals(25_000, client.callTimeoutMillis)
        assertTrue(client.retryOnConnectionFailure)
    }
}
