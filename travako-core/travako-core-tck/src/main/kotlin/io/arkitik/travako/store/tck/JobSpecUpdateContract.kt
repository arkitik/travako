package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** `OnConflict.UPDATE_SPEC`: replace a job's spec and leave its state, fire time and attempt alone. */
abstract class JobSpecUpdateContract : StoreContract() {
    @Test
    fun `a spec only update changes the spec and leaves the state alone`() {
        store.add("a", clock.instant())
        assertTrue(store.complete(claimed().single(), Outcome.Succeeded(null)))
        val before = store.row("a")
        val later = clock.instant().plusSeconds(60)
        val result = store.upsertJob(NewJob(CLUSTER, spec("a", "other"), later, OnConflict.UPDATE_SPEC))
        assertFalse(result.created)
        val row = store.row("a")
        assertEquals("other", row.spec.handler)
        assertEquals(JobStatus.DONE, row.status)
        assertNull(row.nextFireAt)
        assertEquals(before.copy(spec = row.spec, updatedAt = row.updatedAt), row)
    }

    @Test
    fun `a spec only update keeps the fire time and the attempt of a waiting job`() {
        store.add("a", clock.instant())
        val retryAt = clock.instant().plusSeconds(30)
        assertTrue(store.complete(claimed().single(), Outcome.Failed(NextFire(retryAt), retry = true, error = "x")))
        store.upsertJob(NewJob(CLUSTER, spec("a", "other"), clock.instant().plusSeconds(999), OnConflict.UPDATE_SPEC))
        val row = store.row("a")
        assertEquals(retryAt, row.nextFireAt)
        assertEquals(1, row.attempt)
        assertEquals(JobStatus.WAITING, row.status)
    }

    @Test
    fun `a spec only update of an unknown key does nothing`() {
        val result = store.upsertJob(NewJob(CLUSTER, spec("a"), clock.instant(), OnConflict.UPDATE_SPEC))
        assertFalse(result.created)
        assertNull(store.find(CLUSTER, "a"))
    }
}
