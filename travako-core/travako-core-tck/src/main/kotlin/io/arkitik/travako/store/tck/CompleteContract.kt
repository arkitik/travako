package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** Completing a claim: the fence (rule 3) and every outcome (data-model state transitions). */
abstract class CompleteContract : StoreContract() {
    private fun running(): Claim {
        store.add("a", clock.instant())
        return claimed().single()
    }

    private fun later(): Instant = clock.instant().plus(Duration.ofMinutes(5))

    @Test
    fun `success with a next fire returns the job to waiting`() {
        val claim = running()
        assertTrue(store.complete(claim, Outcome.Succeeded(NextFire(later()))))
        val row = store.row("a")
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(later(), row.nextFireAt)
        assertEquals(claim.scheduledAt, row.lastFireAt)
        assertNull(row.owner)
        assertNull(row.leaseUntil)
    }

    @Test
    fun `success without a next fire finishes the job`() {
        assertTrue(store.complete(running(), Outcome.Succeeded(null)))
        assertEquals(JobStatus.DONE, store.row("a").status)
    }

    @Test
    fun `a failure with retry keeps the job waiting and counts the attempt, whatever its error text holds`() {
        val error = "boom, a NUL \u0000, an emoji \uD83D\uDE80 and half of one \uD83D"
        assertTrue(store.complete(running(), Outcome.Failed(NextFire(later()), retry = true, error = error)))
        val row = store.row("a")
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(1, row.attempt)
        assertTrue(row.lastError.orEmpty().startsWith("boom"))
        assertEquals(later(), row.nextFireAt)
    }

    @Test
    fun `a final failure moves a recurring job to its next fire and a one-off job to failed`() {
        assertTrue(store.complete(running(), Outcome.Failed(NextFire(later()), retry = false, error = "boom")))
        assertEquals(0, store.row("a").attempt)
        assertEquals(JobStatus.WAITING, store.row("a").status)
        store.add("b", clock.instant())
        val once = claimed().single()
        assertTrue(store.complete(once, Outcome.Failed(null, retry = false, error = "boom")))
        assertEquals(JobStatus.FAILED, store.row("b").status)
    }

    @Test
    fun `skipped and released outcomes`() {
        val claim = running()
        assertTrue(store.complete(claim, Outcome.Released))
        assertEquals(claim.scheduledAt, store.row("a").nextFireAt)
        assertEquals(JobStatus.WAITING, store.row("a").status)
        val again = claimed().single()
        assertTrue(store.complete(again, Outcome.Skipped(NextFire(later()))))
        assertEquals(later(), store.row("a").nextFireAt)
    }

    @Test
    fun `a stale claim changes nothing and returns false`() {
        val stale = running()
        clock.advance(LEASE.plusSeconds(1))
        store.reclaimExpired(CLUSTER)
        val fresh = claimed(BASE_REQUEST.copy(runnerId = "r2")).single()
        val before = store.row("a")
        assertFalse(store.complete(stale, Outcome.Succeeded(null)))
        assertEquals(before, store.row("a"))
        assertTrue(store.complete(fresh, Outcome.Succeeded(null)))
    }

    @Test
    fun `completing twice or after the job was deleted returns false`() {
        val claim = running()
        assertTrue(store.complete(claim, Outcome.Released))
        assertFalse(store.complete(claim, Outcome.Released))
        val again = claimed().single()
        store.deleteJob(CLUSTER, "a")
        assertFalse(store.complete(again, Outcome.Succeeded(null)))
    }

    @Test
    fun `a retry is claimed again for the fire time of its first try`() {
        val first = running()
        val retryAt = later()
        assertTrue(store.complete(first, Outcome.Failed(NextFire(retryAt), retry = true, error = "boom")))
        clock.advance(Duration.ofMinutes(5))
        val second = claimed().single()
        assertEquals(first.scheduledAt, second.scheduledAt)
        assertEquals(1, second.job.attempt)
        assertTrue(store.complete(second, Outcome.Succeeded(null)))
        assertEquals(first.scheduledAt, store.row("a").lastFireAt)
    }
}
