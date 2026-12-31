package io.arkitik.travako.store.tck

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.RunnerInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Reclaiming expired leases and purging old rows (rule 8). */
abstract class MaintenanceStoreContract : StoreContract() {
    @Test
    fun `reclaim returns expired running jobs to waiting and is idempotent`() {
        store.add("a", clock.instant())
        claimed()
        clock.advance(LEASE.plusSeconds(1))
        assertEquals(1, store.reclaimExpired(CLUSTER))
        assertEquals(0, store.reclaimExpired(CLUSTER))
        val row = store.row("a")
        assertEquals(JobStatus.WAITING, row.status)
        assertNull(row.owner)
        assertNull(row.leaseUntil)
        assertEquals(2L, row.version)
    }

    @Test
    fun `a lease that has not expired and other clusters are left alone`() {
        store.add("a", clock.instant())
        claimed()
        store.add("b", clock.instant(), cluster = "other")
        store.claimDue(BASE_REQUEST.copy(cluster = "other"))
        clock.advance(LEASE.minusSeconds(1))
        assertEquals(0, store.reclaimExpired(CLUSTER))
        clock.advance(Duration.ofMinutes(5))
        assertEquals(1, store.reclaimExpired(CLUSTER))
        assertEquals(JobStatus.RUNNING, store.find("other", "b")?.status)
    }

    @Test
    fun `reclaiming from two callers at once reclaims each job once`() {
        repeat(50) { store.add("j$it", clock.instant()) }
        store.claimDue(BASE_REQUEST.copy(limit = 50))
        clock.advance(LEASE.plusSeconds(1))
        val pool = Executors.newFixedThreadPool(2)
        val counts = (1..2).map { pool.submit<Int> { store.reclaimExpired(CLUSTER) } }
        assertEquals(50, counts.sumOf { it.get(1, TimeUnit.MINUTES) })
        pool.shutdownNow()
    }

    @Test
    fun `purge removes finished jobs and down runners older than the cutoffs`() {
        store.add("done", clock.instant())
        store.complete(claimed().single(), Outcome.Succeeded(null))
        store.add("live", clock.instant())
        store.complete(claimed().single(), Outcome.Succeeded(NextFire(clock.instant().plusSeconds(60))))
        store.registerRunner(RunnerInfo(CLUSTER, "gone", "h", clock.instant(), "t"))
        store.deregisterRunner(CLUSTER, "gone")
        clock.advance(Duration.ofHours(1))
        val result = store.purge(CLUSTER, clock.instant().minusSeconds(60), clock.instant().minusSeconds(60))
        assertEquals(1, result.jobsPurged)
        assertEquals(1, result.runnersPurged)
        assertNull(store.find(CLUSTER, "done"))
        assertEquals(JobStatus.WAITING, store.row("live").status)
    }

    @Test
    fun `purge keeps the finished jobs it is told to keep`() {
        listOf("kept", "gone").forEach {
            store.add(it, clock.instant())
            store.complete(claimed().single(), Outcome.Succeeded(null))
        }
        clock.advance(Duration.ofHours(1))
        val cutoff = clock.instant().minusSeconds(60)
        val keep = (1..1500).map { "other-$it" }.toSet() + "kept"
        assertEquals(1, store.purge(CLUSTER, cutoff, cutoff, keep).jobsPurged)
        assertEquals(JobStatus.DONE, store.row("kept").status)
        assertNull(store.find(CLUSTER, "gone"))
    }

    @Test
    fun `purge removes every old finished job, however many there are`() {
        val keys = (1..2500).map { "j$it" }
        keys.forEach { store.add(it, clock.instant()) }
        var claims = store.claimDue(BASE_REQUEST.copy(limit = keys.size)).claims
        while (claims.isNotEmpty()) {
            claims.forEach { store.complete(it, Outcome.Succeeded(null)) }
            claims = store.claimDue(BASE_REQUEST.copy(limit = keys.size)).claims
        }
        clock.advance(Duration.ofHours(1))
        val cutoff = clock.instant().minusSeconds(60)
        assertEquals(keys.size - 1, store.purge(CLUSTER, cutoff, cutoff, setOf("j1")).jobsPurged)
        assertEquals(listOf("j1"), store.list(CLUSTER, JobFilter()).map { it.spec.key })
    }
}
