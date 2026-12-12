package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.LocalHttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * 다운로드 엔진 검증.
 *
 * 가짜 만화 사이트([LocalHttpServer])를 띄워 실제 HTTP로 받는다. 확인하는 것:
 * - 응답 검증(HTML 오류 페이지·128바이트 미만·매직바이트 불일치)
 * - 재시도(503·시간 초과·연결 끊김)와 재시도하지 않는 실패(400·404·잘못된 주소)
 * - 429의 `Retry-After` 존중
 * - 전역·호스트 동시성 상한(재시도도 세마포어를 통과)
 * - 브라우저 필요 판정(캡차 자동 우회 금지)
 * - 쿠키·UA·Referer 주입과 추적 로그의 값 마스킹
 * - 취소·파일 스트리밍
 */
class DownloadEngineTest {

    @get:Rule
    val temp = TemporaryFolder()

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    private fun client(readTimeoutMillis: Long = 5_000): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(2, TimeUnit.SECONDS)
        .readTimeout(readTimeoutMillis, TimeUnit.MILLISECONDS)
        .callTimeout(readTimeoutMillis + 5_000, TimeUnit.MILLISECONDS)
        .build()

    private fun engine(
        config: DownloadConfig = DownloadConfig.DEFAULT,
        cookieBridge: CookieBridge = CookieBridge.None,
        logger: DownloadLog = DownloadLog.None,
        retryPolicy: RetryPolicy = RetryPolicy(),
        readTimeoutMillis: Long = 5_000
    ): DownloadEngine = DownloadEngine(
        httpClient = client(readTimeoutMillis),
        cookieBridge = cookieBridge,
        configProvider = DownloadConfigProvider { config },
        retryPolicy = retryPolicy,
        logger = logger
    )

    private fun imageRequest(path: String, target: File? = null): DownloadRequest =
        DownloadRequest(url = "${server.baseUrl}$path", referer = "${server.baseUrl}/comic/1", target = target)

    // ---------------------------------------------------------------- 응답 검증

    @Test
    fun `HTML 오류 페이지는 저장하지 않고 영구 실패로 끝난다`() = runBlocking {
        server.imageHtml = "<html><head><title>오류</title></head><body>이미지가 없어요</body></html>"

        val result = engine().download(imageRequest("/img/fig.jpg"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.HTML_PAGE, (result as DownloadResult.PermanentError).reason)
        assertEquals(1, server.requestsTo("/img/fig.jpg").size)
    }

    @Test
    fun `128바이트 미만 응답은 오류 페이지로 본다`() = runBlocking {
        server.imageBody = "tiny".toByteArray()

        val result = engine().download(imageRequest("/img/tiny.jpg"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.TOO_SMALL, (result as DownloadResult.PermanentError).reason)
    }

    @Test
    fun `매직바이트가 이미지가 아니면 거절한다`() = runBlocking {
        server.imageBody = "this is definitely not an image ".repeat(20).toByteArray()
        server.imageContentType = "application/octet-stream"

        val result = engine().download(imageRequest("/img/fake.jpg"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.NOT_IMAGE, (result as DownloadResult.PermanentError).reason)
    }

    @Test
    fun `정상 JPEG는 형식·크기와 함께 성공한다`() = runBlocking {
        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertEquals(256L, result.size)
        assertEquals(ImageMime.JPEG, result.mime)
        assertEquals(1, result.attempts)
        assertNotNull(result.bytes)
        assertEquals(256, result.bytes!!.size)
    }

    @Test
    fun `파일을 주면 스트리밍으로 저장하고 메모리에는 담지 않는다`() = runBlocking {
        val target = File(temp.newFolder("stream"), "001.jpg")

        val result = engine().download(imageRequest("/img/1.jpg", target = target))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        result as DownloadResult.Success
        assertEquals(target, result.file)
        assertNull(result.bytes)
        assertTrue(target.isFile)
        assertEquals(256L, target.length())
        assertEquals(0xFF.toByte(), target.readBytes()[0])
    }

    // ---------------------------------------------------------------- 재시도

    @Test
    fun `503이 두 번 와도 세 번째에 성공한다`() = runBlocking {
        server.imageFailures.set(2)

        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        assertEquals(3, (result as DownloadResult.Success).attempts)
        // 처음 1번 + 재시도 2번 = 3번 요청
        assertEquals(3, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `404는 다시 시도하지 않고 즉시 실패한다`() = runBlocking {
        val result = engine().download(imageRequest("/missing"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.NOT_FOUND, (result as DownloadResult.PermanentError).reason)
        assertEquals(1, server.requestsTo("/missing").size)
    }

    @Test
    fun `400도 즉시 영구 실패한다`() = runBlocking {
        server.imageStatus = 400

        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.BAD_REQUEST, (result as DownloadResult.PermanentError).reason)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `429는 Retry-After를 지켜 다시 시도한다`() = runBlocking {
        server.rateLimitFailures.set(1)
        server.retryAfterSeconds = 1

        val startedAt = System.currentTimeMillis()
        val result = engine().download(imageRequest("/img/1.jpg"))
        val elapsed = System.currentTimeMillis() - startedAt

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
        assertTrue("Retry-After(1초)를 기다려야 해요: ${elapsed}ms", elapsed >= 700L)
    }

    @Test
    fun `시간 초과는 재시도 가능 실패로 돌려준다`() = runBlocking {
        server.imageDelayMs = 800L

        val result = engine(
            retryPolicy = RetryPolicy(maxAttempts = 2, jitterRatio = 0.0),
            readTimeoutMillis = 200
        ).download(imageRequest("/img/1.jpg"))

        assertTrue("재시도 가능 실패여야 해요: $result", result is DownloadResult.RetryableError)
        assertEquals(DownloadFailureReason.TIMEOUT, (result as DownloadResult.RetryableError).reason)
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `연결이 끊기면 재시도 가능 실패로 돌려준다`() = runBlocking {
        server.dropImages = true

        val result = engine(retryPolicy = RetryPolicy(maxAttempts = 2, jitterRatio = 0.0))
            .download(imageRequest("/img/1.jpg"))

        assertTrue("재시도 가능 실패여야 해요: $result", result is DownloadResult.RetryableError)
        assertEquals(DownloadFailureReason.CONNECTION, (result as DownloadResult.RetryableError).reason)
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
    }

    // ---------------------------------------------------------------- 동시성

    @Test
    fun `전역 동시성 상한을 넘지 않는다`() = runBlocking {
        server.imageDelayMs = 120L
        val subject = engine(config = DownloadConfig(globalConcurrency = 3, hostConcurrency = 4))

        val results = withTimeout(15_000) {
            (1..12).map { index ->
                async { subject.download(imageRequest("/img/$index.jpg")) }
            }.awaitAll()
        }

        assertTrue("모두 성공해야 해요", results.all { it is DownloadResult.Success })
        assertTrue("동시 요청이 3장을 넘었어요: ${server.peakImages.get()}", server.peakImages.get() <= 3)
        assertTrue("동시에 받아야 해요: ${server.peakImages.get()}", server.peakImages.get() >= 2)
    }

    @Test
    fun `호스트 동시성 상한을 넘지 않는다`() = runBlocking {
        server.imageDelayMs = 100L
        val subject = engine(config = DownloadConfig(globalConcurrency = 8, hostConcurrency = 2))

        val results = withTimeout(15_000) {
            (1..8).map { index -> async { subject.download(imageRequest("/img/$index.jpg")) } }.awaitAll()
        }

        assertTrue("모두 성공해야 해요", results.all { it is DownloadResult.Success })
        assertTrue("동시 요청이 2장을 넘었어요: ${server.peakImages.get()}", server.peakImages.get() <= 2)
    }

    @Test
    fun `재시도도 같은 세마포어를 통과한다`() = runBlocking {
        server.imageFailures.set(100)
        val subject = engine(
            config = DownloadConfig(globalConcurrency = 8, hostConcurrency = 2),
            retryPolicy = RetryPolicy(maxAttempts = 3, jitterRatio = 0.0)
        )

        val results = withTimeout(20_000) {
            (1..6).map { index -> async { subject.download(imageRequest("/img/$index.jpg")) } }.awaitAll()
        }

        assertTrue("모두 재시도 가능 실패여야 해요", results.all { it is DownloadResult.RetryableError })
        assertTrue("재시도가 상한을 넘었어요: ${server.peakImages.get()}", server.peakImages.get() <= 2)
        assertTrue("각 요청은 3번씩 시도해야 해요", results.all { (it as DownloadResult.RetryableError).attempts == 3 })
    }

    @Test
    fun `취소하면 Cancelled를 돌려주고 세마포어를 반납한다`() = runBlocking {
        server.imageDelayMs = 2_000L
        val subject = engine(config = DownloadConfig(globalConcurrency = 1, hostConcurrency = 1))

        var cancelled: DownloadResult? = null
        val job = launch { cancelled = subject.download(imageRequest("/img/slow.jpg")) }
        delay(200)
        job.cancel()
        job.join()

        assertTrue("취소 결과여야 해요: $cancelled", cancelled is DownloadResult.Cancelled)

        // 취소가 세마포어를 붙잡고 있으면 이 요청이 끝나지 않는다.
        server.imageDelayMs = 0L
        val after = withTimeout(5_000) {
            (1..4).map { index -> async { subject.download(imageRequest("/img/$index.jpg")) } }.awaitAll()
        }
        assertTrue("취소 뒤에도 받을 수 있어야 해요", after.all { it is DownloadResult.Success })
    }

    // ---------------------------------------------------------------- 브라우저 필요

    @Test
    fun `차단 페이지는 자동으로 풀지 않고 NeedsBrowser로 돌려준다`() = runBlocking {
        server.imageHtmlStatus = 403
        server.imageHtml = """
            <html><head><title>Just a moment...</title></head>
            <body><div id="cf-challenge-running">Checking your browser</div></body></html>
        """.trimIndent()

        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("브라우저 필요 상태여야 해요: $result", result is DownloadResult.NeedsBrowser)
        result as DownloadResult.NeedsBrowser
        assertEquals("127.0.0.1", result.host)
        assertEquals("${server.baseUrl}/img/1.jpg", result.originalUrl)
        assertTrue("재시도 토큰이 있어야 해요", result.retryToken.isNotBlank())
        assertTrue("이유가 있어야 해요: ${result.reason}", result.reason.isNotBlank())
        // 자동으로 차단을 풀거나 재시도하지 않는다.
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `200으로 온 캡차 페이지도 브라우저 필요로 판정한다`() = runBlocking {
        server.imageHtml = "<html><body><form id=\"fcaptcha\">captcha</form></body></html>"

        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("브라우저 필요 상태여야 해요: $result", result is DownloadResult.NeedsBrowser)
        assertEquals("captcha", (result as DownloadResult.NeedsBrowser).reason)
    }

    @Test
    fun `막힌 HTML이라도 차단 표식이 없으면 영구 실패다`() = runBlocking {
        server.imageHtmlStatus = 403
        server.imageHtml = "<html><body>접근이 제한되었습니다.</body></html>"

        val result = engine().download(imageRequest("/img/1.jpg"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.FORBIDDEN, (result as DownloadResult.PermanentError).reason)
    }

    // ---------------------------------------------------------------- 세션·로그

    @Test
    fun `CookieBridge의 쿠키와 User-Agent와 Referer가 요청에 실린다`() = runBlocking {
        val bridge = MapCookieBridge(
            cookies = mapOf("127.0.0.1" to "sid=abc123; theme=dark"),
            defaultUserAgent = "KkabiWebView/1.0"
        )

        engine(cookieBridge = bridge).download(imageRequest("/img/1.jpg"))

        val recorded = server.requestsTo("/img/1.jpg").single()
        assertEquals("sid=abc123; theme=dark", recorded.headers["cookie"])
        assertEquals("KkabiWebView/1.0", recorded.headers["user-agent"])
        assertEquals("${server.baseUrl}/comic/1", recorded.referer)
    }

    @Test
    fun `추적 로그는 traceId를 남기고 쿠키 값은 가린다`() = runBlocking {
        val events = ArrayList<Pair<DownloadLog.Event, String>>()
        val fields = ArrayList<Map<String, String>>()
        val logger = DownloadLog { event, _, _, eventFields ->
            synchronized(events) {
                events.add(event to eventFields["host"].orEmpty())
                fields.add(eventFields)
            }
        }
        val bridge = MapCookieBridge(cookies = mapOf("127.0.0.1" to "sid=supersecret"))

        val result = engine(cookieBridge = bridge, logger = logger).download(imageRequest("/img/1.jpg"))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        val kinds = synchronized(events) { events.map { it.first } }
        assertTrue("시작 기록이 있어야 해요: $kinds", DownloadLog.Event.START in kinds)
        assertTrue("시도 기록이 있어야 해요: $kinds", DownloadLog.Event.ATTEMPT in kinds)
        assertTrue("성공 기록이 있어야 해요: $kinds", DownloadLog.Event.SUCCESS in kinds)
        val logged = synchronized(fields) { fields.flatMap { it.values }.joinToString(" ") }
        assertTrue("쿠키 값이 로그에 남으면 안 돼요", !logged.contains("supersecret"))
        assertTrue("traceId가 결과에 있어야 해요", result.traceId.startsWith("dl-"))
    }

    @Test
    fun `잘못된 주소는 요청을 보내지 않고 영구 실패한다`() = runBlocking {
        val result = engine().download(DownloadRequest(url = "not a url at all"))

        assertTrue("영구 실패여야 해요: $result", result is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.INVALID_URL, (result as DownloadResult.PermanentError).reason)
        assertTrue(server.requests.isEmpty())
    }
}
