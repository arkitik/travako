package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Outcome
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** A job deleted while running and created again under the same key is a different job. */
abstract class RecreatedJobContract : StoreContract() {
    @Test
    fun `the claim of a deleted job cannot complete the job created again under its key`() {
        store.add("a", clock.instant())
        val old = claimed().single()
        assertTrue(store.deleteJob(CLUSTER, "a"))
        clock.advance(Duration.ofMillis(1))
        store.add("a", clock.instant())
        val fresh = claimed().single()

        assertFalse(store.complete(old, Outcome.Succeeded(null)), "the old claim completed the new job")
        assertEquals(JobStatus.RUNNING, store.row("a").status)
        assertTrue(store.complete(fresh, Outcome.Succeeded(null)))
        assertEquals(JobStatus.DONE, store.row("a").status)
    }
}
