package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.EVERY_MINUTE
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

internal class BackoffTest {
    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val spec = JobSpec("k", "h", EVERY_MINUTE, maxAttempts = 5, backoff = Duration.ofSeconds(10))

    @Test
    fun `the delay grows with the number of failed tries`() {
        assertEquals(now.plusSeconds(10), Backoff().retryAt(spec, 1, now))
        assertEquals(now.plusSeconds(20), Backoff().retryAt(spec, 2, now))
        assertEquals(now.plusSeconds(30), Backoff().retryAt(spec, 3, now))
    }

    @Test
    fun `no backoff and number of tries is too long to add`() {
        val century = now.plus(Duration.ofDays(36_500))
        assertEquals(century, Backoff().retryAt(spec.copy(backoff = Duration.ofMillis(Long.MAX_VALUE)), 1, now))
        assertEquals(century, Backoff().retryAt(spec.copy(backoff = Duration.ofDays(36_000)), Int.MAX_VALUE, now))
    }

    @Test
    fun `a zero backoff retries at once`() {
        assertEquals(now, Backoff().retryAt(spec.copy(backoff = Duration.ZERO), 4, now))
    }
}
