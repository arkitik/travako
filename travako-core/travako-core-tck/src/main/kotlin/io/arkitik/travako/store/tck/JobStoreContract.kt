package io.arkitik.travako.store.tck

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Creating, changing, finding, listing and deleting jobs (rules 10 and 11, data-model invariant 6). */
abstract class JobStoreContract : StoreContract() {
    @Test
    fun `upsert creates a waiting job`() {
        val result = store.upsertJob(NewJob(CLUSTER, spec("a"), clock.instant()))
        assertTrue(result.created)
        assertEquals(JobStatus.WAITING, result.job.status)
        assertEquals(0L, result.job.version)
        assertEquals(result.job, store.row("a"))
    }

    @Test
    fun `upsert of an existing key updates the spec and reports not created`() {
        store.add("a", clock.instant())
        val later = clock.instant().plusSeconds(60)
        val result = store.upsertJob(NewJob(CLUSTER, spec("a", "other"), later))
        assertFalse(result.created)
        assertEquals("other", store.row("a").spec.handler)
        assertEquals(later, store.row("a").nextFireAt)
    }

    @Test
    fun `keep mode returns the existing row untouched`() {
        val original = store.add("a", clock.instant())
        val kept = NewJob(CLUSTER, spec("a", "other"), clock.instant().plusSeconds(60), OnConflict.KEEP)
        val result = store.upsertJob(kept)
        assertFalse(result.created)
        assertEquals(original, result.job)
        assertEquals(original, store.row("a"))
    }

    @Test
    fun `the same key in two clusters is two jobs`() {
        store.add("a", clock.instant())
        store.add("a", clock.instant(), handler = "x", cluster = "other")
        assertEquals("h", store.row("a").spec.handler)
        assertEquals("x", store.find("other", "a")?.spec?.handler)
    }

    @Test
    fun `upsert never changes the state of a running job`() {
        store.add("a", clock.instant())
        val running = claimed().single().job
        store.upsertJob(NewJob(CLUSTER, spec("a", "other"), clock.instant().plusSeconds(600)))
        val after = store.row("a")
        assertEquals("other", after.spec.handler)
        assertEquals(JobStatus.RUNNING, after.status)
        assertEquals(running.owner, after.owner)
        assertEquals(running.leaseUntil, after.leaseUntil)
        assertEquals(running.version, after.version)
        assertEquals(running.nextFireAt, after.nextFireAt)
    }

    @Test
    fun `find returns null for an unknown job and delete reports whether it existed`() {
        assertNull(store.find(CLUSTER, "missing"))
        store.add("a", clock.instant())
        assertTrue(store.deleteJob(CLUSTER, "a"))
        assertFalse(store.deleteJob(CLUSTER, "a"))
        assertNull(store.find(CLUSTER, "a"))
    }

    @Test
    fun `list filters by status and handler and honours the limit`() {
        store.add("a", clock.instant())
        store.add("b", clock.instant(), handler = "x")
        store.add("c", clock.instant())
        store.setPaused(CLUSTER, "c", true)
        assertEquals(listOf("a", "b", "c"), store.list(CLUSTER, JobFilter()).map { it.spec.key })
        assertEquals(listOf("c"), store.list(CLUSTER, JobFilter(status = setOf(JobStatus.PAUSED))).map { it.spec.key })
        assertEquals(listOf("b"), store.list(CLUSTER, JobFilter(handler = "x")).map { it.spec.key })
        assertEquals(2, store.list(CLUSTER, JobFilter(limit = 2)).size)
        val notH = JobFilter(excludeHandlers = setOf("h"), limit = 1)
        assertEquals(listOf("b"), store.list(CLUSTER, notH).map { it.spec.key })
        assertTrue(store.list("other", JobFilter()).isEmpty())
    }

    @Test
    fun `list filters by due time before it applies the limit, and the time itself is not before`() {
        store.add("a", clock.instant().plusSeconds(60))
        store.add("b", clock.instant())
        store.add("c", clock.instant().minusSeconds(1))
        val due = JobFilter(dueBefore = clock.instant(), limit = 1)
        assertEquals(listOf("c"), store.list(CLUSTER, due).map { it.spec.key })
    }

    @Test
    fun `concurrent upserts of the same key give one job and no error`() {
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        val start = java.util.concurrent.CountDownLatch(1)
        val results = (1..2).map {
            pool.submit<Boolean> {
                start.await()
                store.upsertJob(NewJob(CLUSTER, spec("same"), clock.instant())).created
            }
        }
        start.countDown()
        val created = results.map { it.get(1, java.util.concurrent.TimeUnit.MINUTES) }
        pool.shutdownNow()
        assertEquals(1, created.count { it })
        assertEquals(1, store.list(CLUSTER, JobFilter()).size)
    }
}
