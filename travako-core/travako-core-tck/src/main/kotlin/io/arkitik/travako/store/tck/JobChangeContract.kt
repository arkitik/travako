package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** `updateSchedule` and `updateParams` change what they name and nothing else, and never create a job (rule 16). */
abstract class JobChangeContract : StoreContract() {
    private val hourly = Schedule.every(Duration.ofHours(1))
    private val tenant = mapOf("tenant" to "7")
    private val later get() = clock.instant().plus(Duration.ofHours(2))

    private fun addWithSpec() = spec("a").copy(params = tenant, maxAttempts = 4).also {
        store.upsertJob(NewJob(CLUSTER, it, clock.instant()))
    }

    @Test
    fun `a change of an unknown job creates nothing and returns false`() {
        assertFalse(store.updateSchedule(CLUSTER, "a", hourly, later))
        assertFalse(store.updateParams(CLUSTER, "a", tenant))
        assertNull(store.find(CLUSTER, "a"))
    }

    @Test
    fun `a schedule change moves a waiting job and keeps the rest of its spec`() {
        val spec = addWithSpec()
        val before = store.row("a")
        assertTrue(store.updateSchedule(CLUSTER, "a", hourly, later))
        val row = store.row("a")
        assertEquals(spec.copy(schedule = hourly), row.spec)
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(later, row.nextFireAt)
        assertEquals(before.version + 1, row.version)
    }

    @Test
    fun `a schedule change drops the pending retry and starts a finished job again`() {
        store.add("a", clock.instant())
        store.complete(claimed().single(), Outcome.Failed(NextFire(clock.instant()), retry = true, error = "x"))
        store.updateSchedule(CLUSTER, "a", hourly, clock.instant())
        assertEquals(0, store.row("a").attempt)
        store.complete(claimed().single(), Outcome.Succeeded(null))
        assertEquals(JobStatus.DONE, store.row("a").status)
        assertTrue(store.updateSchedule(CLUSTER, "a", hourly, later))
        assertEquals(JobStatus.WAITING, store.row("a").status)
        assertEquals(later, store.row("a").nextFireAt)
    }

    @Test
    fun `a paused job stays paused`() {
        store.add("a", clock.instant())
        store.setPaused(CLUSTER, "a", true)
        assertTrue(store.updateSchedule(CLUSTER, "a", hourly, later))
        assertTrue(store.updateParams(CLUSTER, "a", tenant))
        assertEquals(JobStatus.PAUSED, store.row("a").status)
        assertEquals(later, store.row("a").nextFireAt)
    }

    @Test
    fun `a changed schedule of a running job decides its next fire and leaves the run alone`() {
        store.add("a", clock.instant())
        val claim = claimed().single()
        assertTrue(store.updateSchedule(CLUSTER, "a", hourly, later))
        val row = store.row("a")
        assertEquals(claim.job.copy(spec = row.spec, nextFireAt = later, updatedAt = row.updatedAt), row)
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
        assertEquals(JobStatus.WAITING, store.row("a").status)
        assertEquals(later, store.row("a").nextFireAt)
    }

    @Test
    fun `the same schedule leaves the fire of a running job as it was`() {
        store.add("a", clock.instant())
        val claim = claimed().single()
        assertTrue(store.updateSchedule(CLUSTER, "a", EVERY_MINUTE, later))
        assertEquals(claim.scheduledAt, store.row("a").nextFireAt)
    }

    @Test
    fun `a job moved onto the time of its last fire has not started that fire`() {
        val fired = clock.instant()
        store.add("a", fired)
        store.complete(claimed().single(), Outcome.Interrupted)
        assertEquals(fired, store.row("a").lastFireAt)
        store.updateSchedule(CLUSTER, "a", hourly, later)
        store.updateSchedule(CLUSTER, "a", EVERY_MINUTE, fired)
        assertNull(store.row("a").lastFireAt)
    }

    @Test
    fun `a params change replaces the params and touches nothing else, also while the job runs`() {
        store.add("a", clock.instant())
        claimed()
        val before = store.row("a")
        assertTrue(store.updateParams(CLUSTER, "a", tenant))
        val row = store.row("a")
        assertEquals(before.copy(spec = before.spec.copy(params = tenant), updatedAt = row.updatedAt), row)
    }
}
