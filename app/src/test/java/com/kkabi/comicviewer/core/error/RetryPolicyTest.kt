package com.kkabi.comicviewer.core.error

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

/** P0-2 — [RetryPolicy]의 횟수·백오프·지터·`Retry-After` 상한 검증. */
class RetryPolicyTest {

    private fun error(
        retryable: Boolean = true,
        wait: Long? = null
    ): ViewerError = ViewerError(
        category = if (retryable) ViewerErrorCategory.SERVER_ERROR else ViewerErrorCategory.NOT_FOUND,
        retryable = retryable,
        suggestedWaitMs = wait,
        safeSummary = "요약",
        causeCode = "TEST",
        httpStatus = if (retryable) 503 else 404,
        host = "example.com"
    )

    @Test
    fun `viewer 정책은 최대 3번 시도하고 300ms와 800ms를 쉰다`() {
        val policy = RetryPolicy.viewer()

        assertEquals(3, policy.maxAttempts)
        assertEquals(2, policy.maxRetries)
        assertEquals(300L, policy.backoffMillis(1))
        assertEquals(800L, policy.backoffMillis(2))
        // 단계가 끝나면 마지막 값을 쓴다.
        assertEquals(800L, policy.backoffMillis(3))
    }

    @Test
    fun `download 기본 정책은 기존과 같이 최대 6번 시도한다`() {
        val policy = RetryPolicy.download()

        assertEquals(6, policy.maxAttempts)
        assertEquals(5, policy.maxRetries)
        assertEquals(0.2, policy.jitterRatio, 0.0001)
        assertEquals(RetryPolicy.DEFAULT_MAX_SUGGESTED_WAIT_MS, policy.maxSuggestedWaitMs)
    }

    @Test
    fun `shouldRetry는 재시도 불가 오류와 최대 횟수를 존중한다`() {
        val policy = RetryPolicy(maxAttempts = 3, jitterRatio = 0.0)

        assertTrue(policy.shouldRetry(error(retryable = true), attemptsDone = 1))
        assertTrue(policy.shouldRetry(error(retryable = true), attemptsDone = 2))
        assertFalse("3번째 시도 뒤에는 더 하지 않는다", policy.shouldRetry(error(retryable = true), attemptsDone = 3))
        assertFalse("재시도 불가 오류는 곧바로 멈춘다", policy.shouldRetry(error(retryable = false), attemptsDone = 1))
    }

    @Test
    fun `delayFor는 Retry-After를 백오프보다 짧지 않게 쓰고 최대값으로 자른다`() {
        val policy = RetryPolicy(
            maxAttempts = 3,
            stepsMillis = listOf(100L, 200L),
            jitterRatio = 0.0,
            maxSuggestedWaitMs = 150L
        )

        assertEquals(120L, policy.delayFor(error(wait = 120L), retryIndex = 1)!!)
        // 2번째 백오프(200)가 제안값(120)보다 크므로 200 → 상한 150.
        assertEquals(150L, policy.delayFor(error(wait = 120L), retryIndex = 2)!!)
        // 제안값(500)은 상한 150으로 잘린다.
        assertEquals(150L, policy.delayFor(error(wait = 500L), retryIndex = 1)!!)
        // 제안값이 없으면 백오프.
        assertEquals(100L, policy.delayFor(error(wait = null), retryIndex = 1)!!)
        assertEquals(150L, policy.delayFor(error(wait = null), retryIndex = 2)!!)
        assertNull("재시도 불가면 대기하지 않는다", policy.delayFor(error(retryable = false), retryIndex = 1))
    }

    @Test
    fun `지터는 정해진 비율 안에서만 흔든다`() {
        val policy = RetryPolicy(
            maxAttempts = 3,
            stepsMillis = listOf(1_000L),
            jitterRatio = 0.2
        )

        repeat(50) {
            val value = policy.backoffMillis(1)
            assertTrue("지터 범위 밖: $value", value in 800L..1_200L)
        }
    }

    @Test
    fun `maxAttempts가 1보다 작으면 만들 수 없다`() {
        assertThrows(IllegalArgumentException::class.java) { RetryPolicy(maxAttempts = 0) }
    }
}
