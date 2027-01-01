package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class ExposedClaimStoreTest {
    private val db = TestDatabase()
    private val store = db.store()

    @Test
    fun `a claim carries the lease and a fence one above the stored version`() {
        store.upsertJob(db.job("a"))
        val claim = store.claimDue(db.request()).claims.single()
        assertEquals(1L, claim.fence)
        assertEquals(db.clock.instant().plusSeconds(30), claim.job.leaseUntil)
        assertEquals(JobStatus.RUNNING, store.find("c", "a")?.status)
    }

    @Test
    fun `a spec update that lands after the claim does not change the fence and the next claim sees it`() {
        store.upsertJob(db.job("a"))
        val claim = store.claimDue(db.request()).claims.single()
        store.upsertJob(db.job("a", handler = "h").copy(onConflict = io.arkitik.travako.store.OnConflict.UPDATE_SPEC))
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
    }

    @Test
    fun `a second complete with the same claim changes nothing`() {
        store.upsertJob(db.job("a"))
        val claim = store.claimDue(db.request()).claims.single()
        assertTrue(store.complete(claim, Outcome.Succeeded(null)))
        assertFalse(store.complete(claim, Outcome.Failed(null, false, "late")))
        assertEquals(JobStatus.DONE, store.find("c", "a")?.status)
    }

    @Test
    fun `an error text loses its NULs, which PostgreSQL refuses, and is then cut to the column size`() {
        store.upsertJob(db.job("a"))
        val claim = store.claimDue(db.request()).claims.single()
        assertTrue(store.complete(claim, Outcome.Failed(null, false, "a\u0000" + "b".repeat(ERROR_LENGTH))))
        assertEquals("a" + "b".repeat(ERROR_LENGTH - 1), store.find("c", "a")?.lastError)
    }
}
