package io.arkitik.travako.store.exposed

import io.arkitik.travako.Schedule
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** What happens when another node changes the row between the read and the update of a schedule change. */
internal class JobChangesTest {
    private val db = TestDatabase()
    private val store = db.store()
    private val rare = Schedule.every(Duration.ofHours(3))
    private val later = db.clock.instant().plus(Duration.ofHours(2))

    /** Changes the schedule of job `a` while [meanwhile] runs just before the update. */
    private fun rescheduleWhile(meanwhile: () -> Unit): Boolean {
        store.upsertJob(db.job("a"))
        val hooked = HookedDataSource(db.dataSource)
        val racing = ExposedStore(StoreParts(hooked, ExposedStoreConfig(), db.source))
        hooked.before({ it.startsWith("UPDATE", true) }, meanwhile)
        return racing.updateSchedule("c", "a", rare, later)
    }

    @Test
    fun `a job claimed meanwhile keeps running and takes the new fire time`() {
        assertTrue(rescheduleWhile { store.claimDue(db.request()) })
        val row = store.find("c", "a")!!
        assertEquals("RUNNING", row.status.name)
        assertEquals("r1", row.owner)
        assertEquals(later, row.nextFireAt)
    }

    @Test
    fun `a job deleted meanwhile is reported as missing`() {
        assertFalse(rescheduleWhile { store.deleteJob("c", "a") })
        assertEquals("0", db.scalar("SELECT COUNT(*) FROM travako_job"))
    }
}
