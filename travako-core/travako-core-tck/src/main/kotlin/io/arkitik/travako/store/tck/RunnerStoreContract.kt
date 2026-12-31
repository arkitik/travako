package io.arkitik.travako.store.tck

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunningRow
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** Runner registration, heartbeat and deregistration (rule 7 and the duplicate-id rule). */
abstract class RunnerStoreContract : StoreContract() {
    private fun runner(id: String = "r1", host: String = "hostA") =
        RunnerInfo(CLUSTER, id, host, clock.instant(), "test")

    @Test
    fun `a heartbeat extends the leases of the runner's own running jobs only`() {
        store.registerRunner(runner("r1"))
        store.add("first", clock.instant())
        store.add("second", clock.instant())
        // Which of two equally due jobs a claim with limit 1 takes is the store's choice; the test follows it.
        val mine = claimed(BASE_REQUEST.copy(handlers = setOf("h"), limit = 1)).single().job.spec.key
        val theirs = claimed(BASE_REQUEST.copy(runnerId = "r2")).single().job.spec.key
        assertTrue(mine != theirs)
        val before = store.row(theirs).leaseUntil
        val later = clock.instant().plusSeconds(120)
        val result = store.heartbeat(CLUSTER, "r1", later)
        assertEquals(1, result.leasesExtended)
        assertEquals(true, result.runnerKnown)
        assertEquals(later, store.row(mine).leaseUntil)
        assertEquals(before, store.row(theirs).leaseUntil)
    }

    @Test
    fun `a heartbeat of an unknown runner reports it unknown`() {
        val result = store.heartbeat(CLUSTER, "nobody", clock.instant().plusSeconds(30))
        assertEquals(0, result.leasesExtended)
        assertFalse(result.runnerKnown)
    }

    @Test
    fun `runningOf lists the runner's running jobs only, with what tells a claim apart`() {
        store.add("first", clock.instant())
        store.add("second", clock.instant())
        val mine = claimed(BASE_REQUEST.copy(limit = 1)).single().job
        claimed(BASE_REQUEST.copy(runnerId = "r2"))
        store.add("waiting", clock.instant().plusSeconds(600))
        assertEquals(listOf(RunningRow(mine.spec.key, mine.version, mine.createdAt)), store.runningOf(CLUSTER, "r1"))
        assertTrue(store.runningOf("other", "r1").isEmpty())
    }

    @Test
    fun `deregistering releases the running jobs at once`() {
        store.registerRunner(runner())
        store.add("a", clock.instant())
        claimed()
        assertEquals(1, store.deregisterRunner(CLUSTER, "r1"))
        assertEquals(JobStatus.WAITING, store.row("a").status)
        assertNull(store.row("a").owner)
        assertEquals(1, store.claimDue(BASE_REQUEST.copy(runnerId = "r2")).claims.size)
    }

    @Test
    fun `registering the same id again releases what the old process left running`() {
        store.registerRunner(runner())
        store.add("a", clock.instant())
        claimed()
        store.registerRunner(runner())
        assertEquals(JobStatus.WAITING, store.row("a").status)
    }

    @Test
    fun `another host cannot take the id of a live runner but can after it stops heartbeating or leaves`() {
        store.registerRunner(runner(host = "hostA"))
        assertThrows(DuplicateRunnerId::class.java) { store.registerRunner(runner(host = "hostB")) }
        store.registerRunner(runner(host = "hostA"))
        clock.advance(Duration.ofSeconds(31))
        store.registerRunner(runner(host = "hostB"))
        store.deregisterRunner(CLUSTER, "r1")
        store.registerRunner(runner(host = "hostC"))
    }
}
