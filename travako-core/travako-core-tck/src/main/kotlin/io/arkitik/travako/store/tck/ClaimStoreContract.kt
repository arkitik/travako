package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** Claiming (rules 1, 2, 4, 5 and 6 of contracts/store-spi.md). */
abstract class ClaimStoreContract : StoreContract() {
    @Test
    fun `a claim makes the job running with owner lease version and fence`() {
        val due = clock.instant()
        store.add("a", due)
        val claim = claimed().single()
        val row = store.row("a")
        assertEquals(JobStatus.RUNNING, row.status)
        assertEquals("r1", row.owner)
        assertEquals(due.plus(LEASE), row.leaseUntil)
        assertEquals(1L, row.version)
        assertEquals(row.version, claim.fence)
        assertEquals(due, claim.scheduledAt)
    }

    @Test
    fun `a job that is not due is not claimed and the next wake time is the earliest future one`() {
        val now = clock.instant()
        store.add("late", now.plusSeconds(120))
        store.add("soon", now.plusSeconds(30))
        val result = store.claimDue(BASE_REQUEST)
        assertTrue(result.claims.isEmpty())
        assertEquals(now.plusSeconds(30), result.nextWakeAt)
    }

    @Test
    fun `no future job means no next wake time`() {
        assertNull(store.claimDue(BASE_REQUEST).nextWakeAt)
    }

    @Test
    fun `the limit caps the claims and the earliest job goes first`() {
        val now = clock.instant()
        store.add("c", now.minusSeconds(10))
        store.add("a", now.minusSeconds(30))
        store.add("b", now.minusSeconds(20))
        assertEquals(listOf("a", "b"), store.claimDue(BASE_REQUEST.copy(limit = 2)).claims.map { it.job.spec.key })
        assertTrue(store.claimDue(BASE_REQUEST.copy(limit = 0)).claims.isEmpty())
    }

    @Test
    fun `a running job is never claimed again`() {
        store.add("a", clock.instant())
        claimed()
        assertTrue(store.claimDue(BASE_REQUEST.copy(runnerId = "r2")).claims.isEmpty())
    }

    @Test
    fun `the scheduled time is kept while the job runs`() {
        val due = clock.instant()
        store.add("a", due)
        claimed()
        clock.advance(Duration.ofSeconds(10))
        assertEquals(due, store.row("a").nextFireAt)
    }

    @Test
    fun `an expired lease is claimable only after it is reclaimed and is then immediately due`() {
        store.add("a", clock.instant())
        claimed()
        clock.advance(LEASE.plusSeconds(1))
        assertTrue(store.claimDue(BASE_REQUEST.copy(runnerId = "r2")).claims.isEmpty())
        assertEquals(1, store.reclaimExpired(CLUSTER))
        val again = claimed(BASE_REQUEST.copy(runnerId = "r2")).single()
        assertEquals(3L, again.fence)
    }

    @Test
    fun `jobs of another cluster are ignored`() {
        store.add("a", clock.instant(), cluster = "other")
        assertTrue(store.claimDue(BASE_REQUEST).claims.isEmpty())
    }
}
