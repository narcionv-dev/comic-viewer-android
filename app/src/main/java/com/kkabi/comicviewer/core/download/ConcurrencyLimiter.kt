package com.kkabi.comicviewer.core.download

import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * 전역·호스트별 동시 요청 제한기.
 *
 * - **전역 상한**(기본 8): 앱 전체에서 동시에 받는 이미지 요청 수.
 * - **호스트 상한**(기본 4): 같은 사이트에서 동시에 받는 요청 수. 소스가 더 작은 값을 주면 그 값.
 *
 * 설정([DownloadConfig])을 요청마다 새로 읽어, 설정을 바꾸면 **다음 요청부터** 적용된다.
 * 이미 받고 있는 요청은 그대로 끝난다(중간에 세마포어를 바꿔 진행 중인 저장을 깨지 않는다).
 * 재시도할 때도 반드시 이 제한기를 다시 통과한다(재시도가 상한을 우회하지 않는다).
 */
class ConcurrencyLimiter(
    private val configProvider: DownloadConfigProvider = DownloadConfigProvider.Default
) {

    /** 지금 설정(범위를 잘라 낸 값). */
    fun config(): DownloadConfig = configProvider.current().normalized()

    /**
     * 전역·호스트 세마포어를 함께 잡고 [block]을 돌린다.
     *
     * @param requestedHostLimit 소스가 요청한 호스트 동시성(설정값과 같은 쪽 중 작은 값을 쓴다).
     * @param effectiveHostLimit 429 적응형 제한 등으로 한시적으로 줄일 때 쓰는 변환 함수.
     */
    suspend fun <T> withPermits(
        host: String,
        requestedHostLimit: Int = DownloadEngine.DEFAULT_HOST_LIMIT,
        effectiveHostLimit: (Int) -> Int = { it },
        block: suspend () -> T
    ): T {
        val config = config()
        val globalLimit = config.globalConcurrency.coerceIn(1, DownloadEngine.MAX_HOST_LIMIT)
        val baseHostLimit = minOf(requestedHostLimit.coerceAtLeast(1), config.hostConcurrency)
            .coerceIn(1, DownloadEngine.MAX_HOST_LIMIT)
        val hostLimit = effectiveHostLimit(baseHostLimit).coerceIn(1, baseHostLimit)

        val global = globalSemaphores.computeIfAbsent(globalLimit) { Semaphore(it) }
        global.acquire()
        try {
            val hostSemaphore = hostSemaphores.computeIfAbsent("$host#$hostLimit") { Semaphore(hostLimit) }
            hostSemaphore.acquire()
            try {
                return block()
            } finally {
                hostSemaphore.release()
            }
        } finally {
            global.release()
        }
    }

    /** 테스트·진단용: 지금 설정의 전역·호스트 상한. */
    fun currentGlobalLimit(): Int = config().globalConcurrency.coerceIn(1, DownloadEngine.MAX_HOST_LIMIT)

    /** 테스트·진단용: 설정과 소스 요청 중 작은 호스트 상한. */
    fun currentHostLimit(requestedHostLimit: Int): Int =
        minOf(requestedHostLimit.coerceAtLeast(1), config().hostConcurrency).coerceIn(1, DownloadEngine.MAX_HOST_LIMIT)

    private val globalSemaphores = ConcurrentHashMap<Int, Semaphore>()
    private val hostSemaphores = ConcurrentHashMap<String, Semaphore>()
}

/**
 * 호스트별 속도 제한·적응형 백오프.
 *
 * - 같은 서버에 요청을 너무 빠르게 몰아넣지 않도록 **최소 요청 간격**(`maxPerSecond`/설정)을 지킨다.
 * - 429가 오면 그 호스트의 동시성을 한 단계 낮추고(예: 4 → 2 → 1) 요청 간격을 배로 늘린다.
 * - 이후 [RECOVERY_WINDOW_MS] 동안 성공이 이어지면 한 단계씩 원래대로 돌아온다.
 *
 * 시각·대기는 주입([clock]·[sleeper])하므로 테스트에서 즉시 검증할 수 있다.
 */
class HostRateLimiter(
    private val clock: () -> Long = System::currentTimeMillis,
    private val sleeper: suspend (Long) -> Unit = { delay(it) }
) {

    private data class Penalty(var steps: Int = 0, var lastRateLimitedAt: Long = 0L)

    private val paceLocks = ConcurrentHashMap<String, Mutex>()
    private val nextAllowedAt = ConcurrentHashMap<String, AtomicLong>()
    private val penalties = ConcurrentHashMap<String, Penalty>()

    /** 429 뒤 동시성을 줄이는 최대 단계(4 → 2 → 1). */
    val maxPenaltySteps: Int get() = MAX_PENALTY_STEPS

    /** 지금 적용할 요청 간격(밀리초). 429 단계마다 배로 늘어난다. */
    fun effectiveIntervalMillis(host: String, baseIntervalMillis: Long): Long {
        if (baseIntervalMillis <= 0L) return 0L
        val steps = penaltySteps(host)
        if (steps <= 0) return baseIntervalMillis
        val multiplier = 1L shl steps
        return baseIntervalMillis.coerceAtMost(Long.MAX_VALUE / multiplier) * multiplier
    }

    /** 지금 적용할 호스트 동시성 상한(429 단계마다 절반, 최소 1). */
    fun effectiveHostLimit(host: String, baseLimit: Int): Int {
        val steps = penaltySteps(host)
        if (steps <= 0) return baseLimit.coerceAtLeast(1)
        return (baseLimit shr steps).coerceAtLeast(1)
    }

    /** 지금 그 호스트의 429 벌점 단계(0이면 정상). */
    fun penaltySteps(host: String): Int = synchronized(penalties) {
        val state = penalties[host.trim().lowercase()] ?: return 0
        val now = clock()
        if (state.lastRateLimitedAt > 0L && now - state.lastRateLimitedAt >= RECOVERY_WINDOW_MS) return 0
        state.steps
    }

    /** 호스트별 최소 간격을 지킨다(예약된 다음 시각까지 기다린다). */
    suspend fun pace(host: String, baseIntervalMillis: Long) {
        val interval = effectiveIntervalMillis(host, baseIntervalMillis)
        if (interval <= 0L) return
        val lock = paceLocks.computeIfAbsent(host) { Mutex() }
        val waitMillis = lock.withLock {
            val now = clock()
            val slot = nextAllowedAt.computeIfAbsent(host) { AtomicLong(0L) }
            val allowed = slot.get()
            val wait = (allowed - now).coerceAtLeast(0L)
            slot.set(maxOf(allowed, now) + interval)
            wait
        }
        if (waitMillis > 0L) sleeper(waitMillis)
    }

    /** 429를 받았다 — 그 호스트의 동시성을 낮추고 간격을 늘린다. */
    fun onRateLimited(host: String) {
        val key = host.trim().lowercase()
        if (key.isEmpty()) return
        synchronized(penalties) {
            val state = penalties.getOrPut(key) { Penalty() }
            state.steps = (state.steps + 1).coerceAtMost(MAX_PENALTY_STEPS)
            state.lastRateLimitedAt = clock()
        }
    }

    /** 성공했다 — 벌점 기간이 지났으면 한 단계씩 풀어 준다. */
    fun onSuccess(host: String) {
        val key = host.trim().lowercase()
        if (key.isEmpty()) return
        synchronized(penalties) {
            val state = penalties[key] ?: return
            val now = clock()
            if (state.lastRateLimitedAt > 0L && now - state.lastRateLimitedAt >= RECOVERY_WINDOW_MS) {
                state.steps = (state.steps - 1).coerceAtLeast(0)
                state.lastRateLimitedAt = if (state.steps == 0) 0L else now
                if (state.steps == 0) penalties.remove(key)
            }
        }
    }

    /** 호스트 하나의 벌점을 즉시 지운다(사용자가 직접 초기화·테스트). */
    fun reset(host: String? = null) {
        if (host == null) penalties.clear() else penalties.remove(host.trim().lowercase())
    }

    companion object {
        const val MAX_PENALTY_STEPS = 2

        /** 429 벌점이 저절로 풀리기까지 필요한 성공 후 시간. */
        const val RECOVERY_WINDOW_MS = 30_000L
    }
}
