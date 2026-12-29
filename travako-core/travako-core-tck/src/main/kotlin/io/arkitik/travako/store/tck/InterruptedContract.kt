package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.RunnerInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** A started fire that was cut short (interrupted, reclaimed, released with its runner) is recorded as started. */
abstract class InterruptedContract : StoreContract() {
    private fun running(): Claim {
        store.add("a", clock.instant())
        return claimed().single()
    }

    private fun later(): Instant = clock.instant().plus(Duration.ofMinutes(5))

    @Test
    fun `an interrupted outcome returns the job to waiting and records that the fire was started`() {
        val claim = running()
        assertNull(store.row("a").lastFireAt)
        assertTrue(store.complete(claim, Outcome.Interrupted))
        val row = store.row("a")
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(claim.scheduledAt, row.nextFireAt)
        assertEquals(claim.scheduledAt, row.lastFireAt)
        assertEquals(0, row.attempt)
        assertNull(row.owner)
        assertNull(row.leaseUntil)
    }

    @Test
    fun `a released outcome does not record a start`() {
        assertTrue(store.complete(running(), Outcome.Released))
        assertNull(store.row("a").lastFireAt)
    }

    @Test
    fun `an interrupted retry keeps the fire time of its first try`() {
        val first = running()
        assertTrue(store.complete(first, Outcome.Failed(NextFire(later()), retry = true, error = "boom")))
        clock.advance(Duration.ofMinutes(5))
        assertTrue(store.complete(claimed().single(), Outcome.Interrupted))
        assertEquals(first.scheduledAt, store.row("a").lastFireAt)
        assertEquals(1, store.row("a").attempt)
    }

    @Test
    fun `reclaim records that the fire was started`() {
        store.add("a", clock.instant())
        val claim = claimed().single()
        clock.advance(LEASE.plusSeconds(1))
        store.reclaimExpired(CLUSTER)
        assertEquals(claim.scheduledAt, store.row("a").lastFireAt)
    }

    @Test
    fun `releasing the jobs of a runner records that the fire was started`() {
        store.registerRunner(RunnerInfo(CLUSTER, "r1", "h", clock.instant(), "t"))
        store.add("a", clock.instant())
        val claim = claimed().single()
        assertEquals(1, store.deregisterRunner(CLUSTER, "r1"))
        assertEquals(claim.scheduledAt, store.row("a").lastFireAt)
    }

    @Test
    fun `a finished job scheduled for its old fire time again is not marked as started`() {
        val claim = running()
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
        store.add("a", claim.scheduledAt)
        assertEquals(JobStatus.WAITING, store.row("a").status)
        assertNull(store.row("a").lastFireAt)
    }

    @Test
    fun `reclaim and runner release keep the fire time of a retry`() {
        store.registerRunner(RunnerInfo(CLUSTER, "r1", "h", clock.instant(), "t"))
        val first = running()
        store.complete(first, Outcome.Failed(NextFire(later()), retry = true, error = "boom"))
        clock.advance(Duration.ofMinutes(5))
        claimed()
        clock.advance(LEASE.plusSeconds(1))
        assertEquals(1, store.reclaimExpired(CLUSTER))
        assertEquals(first.scheduledAt, store.row("a").lastFireAt)
        claimed()
        assertEquals(1, store.deregisterRunner(CLUSTER, "r1"))
        assertEquals(first.scheduledAt, store.row("a").lastFireAt)
    }

    @Test
    fun `moving a waiting job onto its last fire time does not mark it as started`() {
        val claim = running()
        assertTrue(store.complete(claim, Outcome.Succeeded(NextFire(later()))))
        store.add("a", claim.scheduledAt)
        assertEquals(claim.scheduledAt, store.row("a").nextFireAt)
        assertNull(store.row("a").lastFireAt)
        assertTrue(store.complete(claimed().single(), Outcome.Interrupted))
        store.add("a", claim.scheduledAt)
        assertEquals(claim.scheduledAt, store.row("a").lastFireAt)
    }
}
