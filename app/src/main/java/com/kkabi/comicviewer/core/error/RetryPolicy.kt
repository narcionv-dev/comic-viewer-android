package com.kkabi.comicviewer.core.error

import kotlin.random.Random

/**
 * 재시도 정책(P0-2에서 `core/download/`에서 `core/error/`로 옮겨 화면 추출·소설 소스·이미지 다운로드가 함께 쓴다).
 *
 * 기본값([RetryPolicy.download])은 최대 6번 시도(처음 1번 + 재시도 5번)이고, 다시 시도하기 전에
 * 300ms → 800ms → 2초 → 4초 → 8초(+지터)만큼 쉰다. 429의 `Retry-After`가 있으면 그 값을 먼저 쓴다
 * (최대 [maxSuggestedWaitMs]까지만).
 *
 * 페이지 추출([RetryPolicy.viewer])은 기존 동작과 같이 최대 3번 시도(처음 1번 + 재시도 2번)하고
 * 300ms → 800ms를 쉰다(테스트 재현성을 위해 지터 없음).
 *
 * @property maxAttempts 최대 시도 횟수(처음 시도 포함).
 * @property stepsMillis 재시도 전에 쉬는 시간의 기본 단계(1번째 재시도부터).
 * @property jitterRatio ±비율만큼 흔들어 같은 순간에 몰리지 않게 한다. 0이면 정확히 [stepsMillis].
 * @property maxSuggestedWaitMs 한 번에 기다리는 최대 시간(밀리초). 기본 5분.
 */
class RetryPolicy(
    /** 최대 시도 횟수(처음 시도 포함). */
    val maxAttempts: Int = DEFAULT_MAX_ATTEMPTS,
    private val stepsMillis: List<Long> = DEFAULT_STEPS_MILLIS,
    /** ±비율만큼 흔들어 같은 순간에 몰리지 않게 한다. 0이면 정확히 [stepsMillis]. */
    val jitterRatio: Double = 0.2,
    private val random: Random = Random.Default,
    /** `Retry-After`·백오프로 한 번에 기다리는 최대 시간. */
    val maxSuggestedWaitMs: Long = DEFAULT_MAX_SUGGESTED_WAIT_MS
) {

    init {
        require(maxAttempts >= 1) { "maxAttempts는 1 이상이어야 해요." }
        require(jitterRatio >= 0.0) { "jitterRatio는 0 이상이어야 해요." }
        require(maxSuggestedWaitMs >= 0L) { "maxSuggestedWaitMs는 0 이상이어야 해요." }
    }

    /** 처음 시도 말고 다시 시도할 수 있는 최대 횟수. */
    val maxRetries: Int get() = maxAttempts - 1

    /** [retryIndex]번째 재시도(1부터) 전에 쉴 시간. */
    fun backoffMillis(retryIndex: Int): Long {
        if (stepsMillis.isEmpty()) return 0L
        val base = stepsMillis[(retryIndex - 1).coerceIn(0, stepsMillis.size - 1)]
        if (jitterRatio <= 0.0) return base
        val low = (base * (1.0 - jitterRatio)).toLong().coerceAtLeast(0L)
        val high = (base * (1.0 + jitterRatio)).toLong()
        if (high <= low) return base
        return low + random.nextLong(high - low + 1)
    }

    /**
     * [error]를 다시 시도할지. [attemptsDone]은 지금까지 시도한 횟수(방금 실패한 시도 포함)다.
     * 재시도할 수 없는 오류이거나 [maxAttempts]에 닿았으면 false.
     */
    fun shouldRetry(error: ViewerError, attemptsDone: Int): Boolean =
        error.retryable && attemptsDone < maxAttempts

    /**
     * [error] 뒤 [retryIndex]번째 재시도(1부터) 전에 쉴 시간(밀리초).
     * 재시도할 수 없는 오류이면 null. [ViewerError.suggestedWaitMs](`Retry-After` 포함)가 있으면
     * 백오프보다 짧지 않게 그 값을 쓰고, [maxSuggestedWaitMs]를 넘지 않게 자른다.
     */
    fun delayFor(error: ViewerError, retryIndex: Int): Long? {
        if (!error.retryable) return null
        val backoff = backoffMillis(retryIndex)
        val suggested = error.suggestedWaitMs
        val wait = if (suggested != null) maxOf(suggested, backoff) else backoff
        return wait.coerceIn(0L, maxSuggestedWaitMs)
    }

    companion object {
        const val DEFAULT_MAX_ATTEMPTS = 6
        const val DEFAULT_MAX_SUGGESTED_WAIT_MS = 300_000L
        val DEFAULT_STEPS_MILLIS: List<Long> = listOf(300L, 800L, 2_000L, 4_000L, 8_000L)
        private val VIEWER_STEPS_MILLIS: List<Long> = listOf(300L, 800L)

        /** 이미지 다운로드 기본값(기존 `core/download/RetryPolicy`와 같은 값). */
        fun download(): RetryPolicy = RetryPolicy()

        /**
         * 다운로드 엔진 기본값 — 최대 4번 시도(처음 1번 + 재시도 3번), 1초 → 2초 → 4초 → 8초(+지터).
         *
         * 기존 [download]의 6번 시도는 P1 큐·기존 화면 호환이라 그대로 두고, 엔진의 새 기본값만
         * 이 정책을 쓴다.
         */
        fun forDownloadEngine(): RetryPolicy = RetryPolicy(
            maxAttempts = 4,
            stepsMillis = listOf(1_000L, 2_000L, 4_000L, 8_000L)
        )

        /** 페이지·소설 추출 기본값 — 최대 3번 시도, 300ms → 800ms. */
        fun viewer(): RetryPolicy = RetryPolicy(
            maxAttempts = 3,
            stepsMillis = VIEWER_STEPS_MILLIS,
            jitterRatio = 0.0,
            random = Random(0)
        )
    }
}
