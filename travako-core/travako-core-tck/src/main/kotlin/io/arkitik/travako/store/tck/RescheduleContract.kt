package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant

/** A schedule change while the job runs decides its next fire, however the run ends (rule 15). */
abstract class RescheduleContract : StoreContract() {
    private fun running(): Claim {
        store.add("a", clock.instant())
        return claimed().single()
    }

    private fun later(): Instant = clock.instant().plus(Duration.ofHours(2))

    private fun change(at: Instant, onConflict: OnConflict = OnConflict.UPDATE) {
        val changed = spec("a").copy(schedule = Schedule.every(Duration.ofHours(1)))
        store.upsertJob(NewJob(CLUSTER, changed, at, onConflict))
    }

    private fun assertWaitingFor(at: Instant) {
        val row = store.row("a")
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(at, row.nextFireAt)
        assertEquals(0, row.attempt)
    }

    @Test
    fun `the new fire time wins over the outcome of the old schedule`() {
        val outcomes = listOf(
            Outcome.Succeeded(NextFire(clock.instant().plusSeconds(1))), Outcome.Succeeded(null),
            Outcome.Failed(NextFire(clock.instant().plusSeconds(1)), retry = true, error = "boom"),
            Outcome.Failed(null, retry = false, error = "boom"), Outcome.Skipped(null),
        )
        outcomes.forEach { outcome ->
            val claim = running()
            val at = later()
            change(at)
            assertEquals(JobStatus.RUNNING, store.row("a").status)
            assertTrue(store.complete(claim, outcome))
            assertWaitingFor(at)
            store.deleteJob(CLUSTER, "a")
        }
    }

    @Test
    fun `an interrupted run that was rescheduled does not mark the new fire as started`() {
        val claim = running()
        val at = later()
        change(at)
        assertTrue(store.complete(claim, Outcome.Interrupted))
        assertWaitingFor(at)
        assertNull(store.row("a").lastFireAt)
    }

    @Test
    fun `a reclaimed run that was rescheduled does not mark the new fire as started`() {
        running()
        val at = later()
        change(at)
        clock.advance(LEASE.plusSeconds(1))
        assertEquals(1, store.reclaimExpired(CLUSTER))
        assertWaitingFor(at)
        assertNull(store.row("a").lastFireAt)
    }

    @Test
    fun `a running job keeps its fire time when only other parts of the spec change`() {
        val claim = running()
        store.upsertJob(NewJob(CLUSTER, spec("a").copy(maxAttempts = 9), later()))
        change(later(), OnConflict.UPDATE_SPEC)
        assertEquals(claim.scheduledAt, store.row("a").nextFireAt)
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
        assertEquals(JobStatus.DONE, store.row("a").status)
    }

    @Test
    fun `a new fire time that passed during the run is due now, not late`() {
        val claim = running()
        change(clock.instant().plusSeconds(60))
        clock.advance(Duration.ofMinutes(10))
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
        assertWaitingFor(clock.instant())
    }
}
