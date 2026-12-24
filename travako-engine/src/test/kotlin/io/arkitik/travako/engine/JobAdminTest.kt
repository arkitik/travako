package io.arkitik.travako.engine

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.jobSpec
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class JobAdminTest {
    private val kit = StoreKit()
    private val admin = JobAdmin(CLUSTER, kit.store, SpecWriter(CLUSTER, kit.store, kit.store, NextFireCalculator()))

    private fun every(seconds: Long) = Schedule.every(Duration.ofSeconds(seconds))

    @Test
    fun `schedule creates a waiting job with its first fire computed`() {
        val view = admin.schedule(jobSpec("a", "h") { schedule(every(30)); params("k" to "v") })
        assertEquals(JobStatus.WAITING, view.status)
        assertEquals(mapOf("k" to "v"), view.params)
        assertTrue(view.nextFireAt != null)
    }

    @Test
    fun `scheduleIfAbsent keeps an existing job`() {
        assertTrue(admin.scheduleIfAbsent(spec("a")))
        assertFalse(admin.scheduleIfAbsent(spec("a", schedule = every(5))))
        assertEquals(EVERY_MINUTE, admin.get("a")?.schedule)
    }

    @Test
    fun `reschedule and updateParams change one thing`() {
        admin.schedule(spec("a"))
        assertEquals(every(5), admin.reschedule("a", every(5))?.schedule)
        val updated = admin.updateParams("a", mapOf("x" to "1"))
        assertEquals(mapOf("x" to "1"), updated?.params)
        assertEquals(every(5), updated?.schedule)
    }

    @Test
    fun `unknown keys give null or false`() {
        assertNull(admin.reschedule("none", every(5)))
        assertNull(admin.updateParams("none", emptyMap()))
        assertNull(admin.get("none"))
        assertFalse(admin.pause("none"))
        assertFalse(admin.resume("none"))
        assertFalse(admin.triggerNow("none"))
        assertFalse(admin.cancel("none"))
    }

    @Test
    fun `pause resume cancel and list`() {
        admin.schedule(spec("a"))
        admin.schedule(spec("b", handler = "other"))
        assertTrue(admin.pause("a"))
        assertEquals(JobStatus.PAUSED, admin.get("a")?.status)
        assertEquals(listOf("a"), admin.list(JobFilter(status = setOf(JobStatus.PAUSED))).map { it.key })
        assertEquals(listOf("b"), admin.list(JobFilter(handler = "other")).map { it.key })
        assertTrue(admin.resume("a"))
        assertEquals(JobStatus.WAITING, admin.get("a")?.status)
        assertTrue(admin.cancel("a"))
        assertNull(admin.get("a"))
    }
}
