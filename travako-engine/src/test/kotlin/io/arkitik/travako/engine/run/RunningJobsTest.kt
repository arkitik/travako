package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.StoreKit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class RunningJobsTest {
    private val jobs = RunningJobs()
    private val ctx = RunContext(StoreKit().claim(), "r1")

    @Test
    fun `tracks runs in progress`() {
        jobs.add(ctx)
        assertEquals(1, jobs.count())
        jobs.remove(ctx)
        assertEquals(0, jobs.count())
    }

    @Test
    fun `cancel all cancels every run`() {
        jobs.add(ctx)
        jobs.cancelAll()
        assertTrue(ctx.isCancelled)
    }
}
