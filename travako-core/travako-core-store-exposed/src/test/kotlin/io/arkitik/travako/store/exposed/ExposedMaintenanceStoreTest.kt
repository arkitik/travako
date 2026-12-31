package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.RunnerInfo
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

    @Test
    fun `purge deletes many finished jobs by id, a thousand at a time`() {
        repeat(FINISHED) { store.upsertJob(db.job("j$it")) }
        db.sql("UPDATE travako_job SET status = 'DONE'")
        db.clock.advance(Duration.ofDays(2))
        val deletes = mutableListOf<String>()
        val watched = HookedDataSource(db.dataSource).apply {
            // The matcher never matches: it only notes every delete of jobs.
            before({ sql ->
                deletes += listOfNotNull(sql.takeIf { it.startsWith("DELETE FROM TRAVAKO_JOB", true) })
                false
            }) {}
        }
        val result = ExposedStore(StoreParts(watched, ExposedStoreConfig(), db.source))
            .purge("c", db.clock.instant(), db.clock.instant())
        assertEquals(FINISHED, result.jobsPurged)
        assertEquals("0", db.scalar("SELECT COUNT(*) FROM travako_job"))
        assertEquals(3, deletes.size)
        assertTrue(deletes.all { "travako_job.id in (" in it.lowercase() }, deletes.first().take(200))
    }

    private companion object {
        const val FINISHED = 2_500
    }
}
