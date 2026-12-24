package com.kkabi.comicviewer.core.download

import com.kkabi.comicviewer.core.LocalHttpServer
import com.kkabi.comicviewer.core.error.RetryPolicy
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.util.Collections
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

/**
 * 재시도 정책(12) · 429 처리(13) · 호스트 제한기(14) · 전역 제한기(15) 검증.
 */
class RetryAndConcurrencyTest {

    private lateinit var server: LocalHttpServer

    @Before
    fun setUp() {
        server = LocalHttpServer()
    }

    @After
    fun tearDown() {
        server.close()
    }

    // ---------------------------------------------------------------- 12. RetryPolicy

    @Test
    fun `다운로드 엔진 기본 정책은 최대 4번 시도에 지수 백오프다`() {
        val policy = RetryPolicy.forDownloadEngine()
        assertEquals(4, policy.maxAttempts)
        assertEquals(3, policy.maxRetries)

        // 지터 ±20% 안에서 1초 → 2초 → 4초 → 8초.
        assertTrue(policy.backoffMillis(1) in 800L..1_200L)
        assertTrue(policy.backoffMillis(2) in 1_600L..2_400L)
        assertTrue(policy.backoffMillis(3) in 3_200L..4_800L)
        assertTrue(policy.backoffMillis(4) in 6_400L..9_600L)
    }

    @Test
    fun `기존 기본 정책 6번 시도는 그대로 남아 있다`() {
        assertEquals(6, RetryPolicy().maxAttempts)
        assertEquals(6, RetryPolicy.download().maxAttempts)
        assertEquals(3, RetryPolicy.viewer().maxAttempts)
    }

    @Test
    fun `지터는 정한 비율 안에서만 흔들린다`() {
        val fixed = RetryPolicy(maxAttempts = 4, stepsMillis = listOf(1000L), jitterRatio = 0.5, random = Random(1))
        val values = (1..20).map { fixed.backoffMillis(1) }
        assertTrue("하한: $values", values.all { it in 500L..1500L })
        assertTrue("값이 흔들려야 해요: $values", values.distinct().size > 1)

        val none = RetryPolicy(maxAttempts = 4, stepsMillis = listOf(1000L), jitterRatio = 0.0)
        assertEquals(1000L, none.backoffMillis(1))
    }

    // ---------------------------------------------------------------- 엔진 재시도

    private fun engine(
        retryPolicy: RetryPolicy = RetryPolicy.forDownloadEngine(),
        waits: MutableList<Long>? = null,
        config: DownloadConfig = DownloadConfig.DEFAULT,
        cookieBridge: CookieBridge = CookieBridge.None
    ): DownloadEngine = DownloadEngine(
        httpClient = OkHttpClient.Builder()
            .connectTimeout(2, TimeUnit.SECONDS)
            .readTimeout(5, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build(),
        cookieBridge = cookieBridge,
        configProvider = DownloadConfigProvider { config },
        retryPolicy = retryPolicy,
        sleeper = { millis -> waits?.add(millis) }
    )

    @Test
    fun `엔진 기본값은 실패가 계속되면 4번 시도하고 멈춘다`() = runBlocking {
        server.imageFailures.set(100)
        val waits = Collections.synchronizedList(ArrayList<Long>())

        val result = engine(waits = waits).download(DownloadRequest(url = "${server.baseUrl}/img/1.jpg"))

        assertTrue(result is DownloadResult.RetryableError)
        assertEquals(4, (result as DownloadResult.RetryableError).attempts)
        assertEquals(4, server.requestsTo("/img/1.jpg").size)
        assertEquals(3, waits.size)
    }

    @Test
    fun `네 번째 시도에서 성공하면 성공으로 끝난다`() = runBlocking {
        server.imageFailures.set(3)

        val result = engine().download(DownloadRequest(url = "${server.baseUrl}/img/1.jpg"))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        assertEquals(4, (result as DownloadResult.Success).attempts)
        assertEquals(4, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `403과 401은 다시 시도하지 않고 즉시 멈춘다`() = runBlocking {
        server.imageStatus = 403
        val forbidden = engine().download(DownloadRequest(url = "${server.baseUrl}/img/1.jpg"))
        assertTrue(forbidden is DownloadResult.PermanentError)
        assertEquals(DownloadFailureReason.FORBIDDEN, (forbidden as DownloadResult.PermanentError).reason)
        assertEquals(1, server.requestsTo("/img/1.jpg").size)
        assertEquals(DownloadErrorType.HTTP_403, DownloadErrors.from(forbidden)!!.type)

        server.imageStatus = 401
        val unauthorized = engine().download(DownloadRequest(url = "${server.baseUrl}/img/2.jpg"))
        assertTrue("401은 브라우저 로그인 안내가 필요해요: $unauthorized", unauthorized is DownloadResult.NeedsBrowser)
        assertEquals("login_required", (unauthorized as DownloadResult.NeedsBrowser).reason)
        assertEquals(1, server.requestsTo("/img/2.jpg").size)
        assertEquals(DownloadErrorType.LOGIN_REQUIRED, DownloadErrors.from(unauthorized)!!.type)
    }

    // ---------------------------------------------------------------- 13. 429

    @Test
    fun `429는 지수 백오프보다 Retry-After를 먼저 쓴다`() = runBlocking {
        server.rateLimitFailures.set(1)
        server.retryAfterSeconds = 1
        val waits = Collections.synchronizedList(ArrayList<Long>())
        val policy = RetryPolicy(maxAttempts = 2, stepsMillis = listOf(10L), jitterRatio = 0.0)

        val result = engine(retryPolicy = policy, waits = waits)
            .download(DownloadRequest(url = "${server.baseUrl}/img/1.jpg"))

        assertTrue("성공해야 해요: $result", result is DownloadResult.Success)
        assertEquals(1, waits.size)
        assertEquals(1_000L, waits.single())
    }

    @Test
    fun `Retry-After가 없으면 백오프를 쓰고 429는 재시도 가능 실패다`() = runBlocking {
        server.rateLimitFailures.set(100)
        val waits = Collections.synchronizedList(ArrayList<Long>())
        val policy = RetryPolicy(maxAttempts = 2, stepsMillis = listOf(42L), jitterRatio = 0.0)

        val result = engine(retryPolicy = policy, waits = waits)
            .download(DownloadRequest(url = "${server.baseUrl}/img/1.jpg"))

        assertTrue(result is DownloadResult.RetryableError)
        assertEquals(DownloadFailureReason.RATE_LIMITED, (result as DownloadResult.RetryableError).reason)
        assertEquals(42L, waits.single())
        assertEquals(DownloadErrorType.HTTP_429, DownloadErrors.from(result)!!.type)
        assertEquals(2, server.requestsTo("/img/1.jpg").size)
    }

    @Test
    fun `429가 반복되면 호스트 동시성을 낮추고 간격을 늘린다`() {
        var now = 1_000L
        val sleeps = ArrayList<Long>()
        val limiter = HostRateLimiter(clock = { now }, sleeper = { sleeps.add(it) })

        assertEquals(4, limiter.effectiveHostLimit("site", 4))
        assertEquals(250L, limiter.effectiveIntervalMillis("site", 250))

        limiter.onRateLimited("site")
        assertEquals(1, limiter.penaltySteps("site"))
        assertEquals(2, limiter.effectiveHostLimit("site", 4))
        assertEquals(500L, limiter.effectiveIntervalMillis("site", 250))

        limiter.onRateLimited("site")
        limiter.onRateLimited("site")
        assertEquals(2, limiter.penaltySteps("site"))
        assertEquals(1, limiter.effectiveHostLimit("site", 4))
        assertEquals(1_000L, limiter.effectiveIntervalMillis("site", 250))

        // 30초가 지나고 성공하면 한 단계씩 풀린다.
        now += HostRateLimiter.RECOVERY_WINDOW_MS + 1
        limiter.onSuccess("site")
        assertEquals(1, limiter.penaltySteps("site"))
        assertEquals(2, limiter.effectiveHostLimit("site", 4))

        now += HostRateLimiter.RECOVERY_WINDOW_MS + 1
        limiter.onSuccess("site")
        assertEquals(0, limiter.penaltySteps("site"))
        assertEquals(4, limiter.effectiveHostLimit("site", 4))
        assertEquals(250L, limiter.effectiveIntervalMillis("site", 250))
    }

    @Test
    fun `호스트별 최소 요청 간격을 지킨다`() = runBlocking {
        var now = 1_000L
        val sleeps = ArrayList<Long>()
        val limiter = HostRateLimiter(clock = { now }, sleeper = { sleeps.add(it) })

        limiter.pace("site", 250L)
        assertTrue("첫 요청은 기다리지 않아요", sleeps.isEmpty())

        now += 100L
        limiter.pace("site", 250L)
        assertEquals(150L, sleeps.single())
        assertEquals(150L, sleeps.single())
    }

    // ---------------------------------------------------------------- 14. HostLimiter

    @Test
    fun `호스트 동시성 상한을 지킨다`() = runBlocking(Dispatchers.Default) {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val limiter = ConcurrencyLimiter(DownloadConfigProvider { DownloadConfig(globalConcurrency = 8, hostConcurrency = 4) })

        (1..12).map {
            async {
                limiter.withPermits("host-a", 4) {
                    val now = active.incrementAndGet()
                    peak.updateAndGet { previous -> maxOf(previous, now) }
                    delay(40)
                    active.decrementAndGet()
                }
            }
        }.awaitAll()

        assertTrue("호스트 동시성이 4를 넘었어요: ${peak.get()}", peak.get() <= 4)
        assertTrue("동시에 받아야 해요: ${peak.get()}", peak.get() >= 2)
    }

    @Test
    fun `적응형 벌점은 호스트 세마포어 상한을 낮춘다`() = runBlocking(Dispatchers.Default) {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val limiter = ConcurrencyLimiter(DownloadConfigProvider { DownloadConfig(globalConcurrency = 8, hostConcurrency = 4) })

        (1..8).map {
            async {
                limiter.withPermits("host-b", 4, effectiveHostLimit = { _ -> 1 }) {
                    val now = active.incrementAndGet()
                    peak.updateAndGet { previous -> maxOf(previous, now) }
                    delay(30)
                    active.decrementAndGet()
                }
            }
        }.awaitAll()

        assertEquals(1, peak.get())
    }

    @Test
    fun `소스가 요청한 호스트 상한이 설정보다 작으면 그 값을 쓴다`() = runBlocking(Dispatchers.Default) {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val limiter = ConcurrencyLimiter(DownloadConfigProvider { DownloadConfig(globalConcurrency = 8, hostConcurrency = 4) })

        (1..6).map {
            async {
                limiter.withPermits("host-c", 2) {
                    val now = active.incrementAndGet()
                    peak.updateAndGet { previous -> maxOf(previous, now) }
                    delay(40)
                    active.decrementAndGet()
                }
            }
        }.awaitAll()

        assertEquals(2, peak.get())
    }

    // ---------------------------------------------------------------- 15. GlobalLimiter

    @Test
    fun `전역 동시성 상한 8을 넘지 않는다`() = runBlocking(Dispatchers.Default) {
        val active = AtomicInteger(0)
        val peak = AtomicInteger(0)
        val limiter = ConcurrencyLimiter(DownloadConfigProvider { DownloadConfig(globalConcurrency = 8, hostConcurrency = 4) })

        (1..24).map { index ->
            async {
                limiter.withPermits("host-${index % 4}", 4) {
                    val now = active.incrementAndGet()
                    peak.updateAndGet { previous -> maxOf(previous, now) }
                    delay(40)
                    active.decrementAndGet()
                }
            }
        }.awaitAll()

        assertTrue("전역 동시성이 8을 넘었어요: ${peak.get()}", peak.get() <= 8)
        assertTrue("동시에 받아야 해요: ${peak.get()}", peak.get() >= 4)
    }

    @Test
    fun `설정을 바꾸면 다음 요청부터 새 상한을 쓴다`() = runBlocking {
        val config = MutableDownloadConfig(DownloadConfig(globalConcurrency = 2, hostConcurrency = 1))
        val limiter = ConcurrencyLimiter(config)
        assertEquals(2, limiter.currentGlobalLimit())
        assertEquals(1, limiter.currentHostLimit(4))

        config.update(DownloadConfig(globalConcurrency = 6, hostConcurrency = 3))
        assertEquals(6, limiter.currentGlobalLimit())
        assertEquals(3, limiter.currentHostLimit(4))
    }
}
