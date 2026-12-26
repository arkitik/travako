package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.RunnerInfo
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ExposedMaintenanceStoreTest {
    private val db = TestDatabase()
    private val store = db.store()

    @Test
    fun `reclaim grows the version of every job it frees`() {
        store.upsertJob(db.job("a"))
        store.claimDue(db.request())
        db.clock.advance(Duration.ofMinutes(5))
        assertEquals(1, store.reclaimExpired("c"))
        assertEquals("2", db.scalar("SELECT version FROM travako_job"))
        assertEquals(0, store.reclaimExpired("c"))
    }

    @Test
    fun `purge removes finished jobs and runners that are down, nothing else`() {
        store.registerRunner(RunnerInfo("c", "r1", "h", db.clock.instant(), "4"))
        store.deregisterRunner("c", "r1")
        store.upsertJob(db.job("live"))
        db.clock.advance(Duration.ofDays(2))
        val result = store.purge("c", db.clock.instant(), db.clock.instant())
        assertEquals(0 to 1, result.jobsPurged to result.runnersPurged)
        assertEquals("1", db.scalar("SELECT COUNT(*) FROM travako_job"))
    }
}
