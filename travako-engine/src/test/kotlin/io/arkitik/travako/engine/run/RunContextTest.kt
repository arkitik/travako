package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.StoreKit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class RunContextTest {
    private val kit = StoreKit()
    private val claim = kit.claim(JobSpec("k", "h", EVERY_MINUTE, mapOf("a" to "1")))
    private val ctx = RunContext(claim, "r1")

    @Test
    fun `the context describes the run`() {
        assertEquals("k", ctx.jobKey)
        assertEquals("h", ctx.handler)
        assertEquals(mapOf("a" to "1"), ctx.params)
        assertEquals(claim.scheduledAt, ctx.scheduledAt)
        assertEquals("r1", ctx.runnerId)
        assertEquals(1, ctx.attempt)
        assertEquals(claim.fence, ctx.fence)
    }

    @Test
    fun `the idempotency key is cluster key and scheduled time`() {
        assertEquals("c/k/${claim.scheduledAt}", ctx.idempotencyKey)
    }

    @Test
    fun `cancel flips the flag`() {
        assertFalse(ctx.isCancelled)
        ctx.cancel()
        assertTrue(ctx.isCancelled)
    }

    private fun fresh() = RunContext(claim, "r1")

    @Test
    fun `a run is cut short by shutdown or by a cancel the job saw, never by a timeout`() {
        assertFalse(fresh().wasCutShort())
        assertFalse(fresh().apply { cancel() }.wasCutShort())
        assertTrue(fresh().apply { cancel(); isCancelled }.wasCutShort())
        assertTrue(fresh().apply { shutDown() }.wasCutShort())
        assertFalse(fresh().apply { timedOut(); shutDown() }.wasCutShort())
        assertFalse(fresh().apply { isCancelled }.wasCutShort())
    }

    @Test
    fun `the lease is lost once`() {
        assertTrue(ctx.loseLease())
        assertFalse(ctx.loseLease())
        assertTrue(ctx.isLeaseLost)
    }
}
