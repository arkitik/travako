package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Pause, resume and trigger (data-model state transitions). */
abstract class JobStateContract : StoreContract() {
    @Test
    fun `a paused job is not claimed until it is resumed`() {
        store.add("a", clock.instant())
        assertTrue(store.setPaused(CLUSTER, "a", true))
        assertEquals(JobStatus.PAUSED, store.row("a").status)
        assertTrue(store.claimDue(BASE_REQUEST).claims.isEmpty())
        assertTrue(store.setPaused(CLUSTER, "a", false))
        assertEquals(JobStatus.WAITING, store.row("a").status)
        assertEquals(1, store.claimDue(BASE_REQUEST).claims.size)
    }

    @Test
    fun `pausing a running job takes effect when the run completes`() {
        store.add("a", clock.instant())
        val claim = claimed().single()
        assertTrue(store.setPaused(CLUSTER, "a", true))
        assertEquals(JobStatus.RUNNING, store.row("a").status)
        assertTrue(store.complete(claim, Outcome.Succeeded(NextFire(clock.instant().plusSeconds(60)))))
        assertEquals(JobStatus.PAUSED, store.row("a").status)
    }

    @Test
    fun `pause and resume report false for an unknown job or the wrong state`() {
        assertFalse(store.setPaused(CLUSTER, "missing", true))
        store.add("a", clock.instant())
        assertFalse(store.setPaused(CLUSTER, "a", false))
        assertTrue(store.setPaused(CLUSTER, "a", true))
        assertFalse(store.setPaused(CLUSTER, "a", true))
    }

    @Test
    fun `every change of a job that is not running raises its version by one`() {
        store.add("a", clock.instant())
        val changes = listOf(
            { store.triggerNow(CLUSTER, "a") },
            { store.setPaused(CLUSTER, "a", true) },
            { store.setPaused(CLUSTER, "a", false) },
            { store.upsertJob(NewJob(CLUSTER, store.row("a").spec, clock.instant())) },
        )
        changes.forEachIndexed { index, change ->
            change()
            assertEquals(index + 1L, store.row("a").version, "after change $index")
        }
    }

    @Test
    fun `trigger now makes a waiting job due`() {
        store.add("a", clock.instant().plusSeconds(3600))
        assertTrue(store.claimDue(BASE_REQUEST).claims.isEmpty())
        assertTrue(store.triggerNow(CLUSTER, "a"))
        assertEquals(1, store.claimDue(BASE_REQUEST).claims.size)
    }

    @Test
    fun `trigger now is false for an unknown, paused or running job`() {
        assertFalse(store.triggerNow(CLUSTER, "missing"))
        store.add("a", clock.instant())
        store.setPaused(CLUSTER, "a", true)
        assertFalse(store.triggerNow(CLUSTER, "a"))
        store.setPaused(CLUSTER, "a", false)
        claimed()
        assertFalse(store.triggerNow(CLUSTER, "a"))
    }
}
