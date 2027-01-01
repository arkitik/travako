package io.arkitik.travako.engine.run

import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A store that refuses what it cannot hold: an error text over 200 characters, or anything while [broken]. */
private class PickyClaims(private val inner: ClaimStore) : ClaimStore by inner {
    var broken = false
    var maxError = 200
    var asciiOnly = false

    override fun complete(claim: Claim, outcome: Outcome): Boolean {
        if (broken) error("always refused")
        if (asciiOnly && outcome is Outcome.Failed && outcome.error.orEmpty().any { it !in ' '..'~' }) error("bad text")
        if (outcome is Outcome.Failed && (outcome.error?.length ?: 0) > maxError) error("value too long")
        return inner.complete(claim, outcome)
    }
}

/** An outage never loses or rewrites an outcome; only a poison Failed text is shortened, and never blocks the rest. */
internal class CompletionsTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val claims = PickyClaims(kit.store)
    private val completions = Completions(claims, ListenerDispatcher(listOf(recorder)))
    private val retryAt get() = NextFire(kit.clock.instant().plusSeconds(60))
    private val longOutage = 10 * COMPLETE_ATTEMPTS

    private fun flushTimes(times: Int, reachable: Boolean) = repeat(times) { completions.flush(reachable) }

    @Test
    fun `an outage longer than the cap loses nothing and a success is stored as DONE once the store is back`() {
        claims.broken = true
        completions.complete(kit.claim(), Outcome.Succeeded(null))
        flushTimes(longOutage, reachable = false)
        flushTimes(longOutage, reachable = true)
        assertEquals(1, completions.pending())
        claims.broken = false
        completions.flush(storeReachable = true)
        assertEquals(0, completions.pending())
        assertEquals(JobStatus.DONE, kit.store.find("c", "job")?.status)
    }

    @Test
    fun `an outage longer than the cap hands a released job back unchanged`() {
        claims.broken = true
        completions.complete(kit.claim(), Outcome.Released)
        flushTimes(longOutage, reachable = true)
        claims.broken = false
        completions.flush(storeReachable = true)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING to 0, row.status to row.attempt)
    }

    @Test
    fun `an outage does not shorten the error of a failure`() {
        claims.maxError = Int.MAX_VALUE
        claims.broken = true
        completions.complete(kit.claim(), Outcome.Failed(retryAt, retry = true, error = "e".repeat(250)))
        flushTimes(longOutage, reachable = false)
        claims.broken = false
        completions.flush(storeReachable = true)
        assertEquals(250, kit.store.find("c", "job")?.lastError?.length)
    }

    @Test
    fun `a poison error text is shortened and stored with its retry kept`() {
        completions.complete(kit.claim(), Outcome.Failed(retryAt, retry = true, error = "x".repeat(5_000)))
        flushTimes(COMPLETE_ATTEMPTS + 1, reachable = true)
        assertEquals(0, completions.pending())
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING to 1, row.status to row.attempt)
        assertEquals(200, row.lastError?.length)
    }

    @Test
    fun `an error text with characters the store refuses is reduced to ASCII and stored with its retry kept`() {
        claims.asciiOnly = true
        completions.complete(kit.claim(), Outcome.Failed(retryAt, retry = true, error = "caf\u00e9 \u0000 end"))
        flushTimes(COMPLETE_ATTEMPTS + 1, reachable = true)
        assertEquals(0, completions.pending())
        assertEquals("caf? ? end" to 1, kit.store.find("c", "job")!!.let { it.lastError to it.attempt })
    }

    @Test
    fun `a poison head does not block the outcome behind it while the store is reachable`() {
        completions.complete(kit.claim(), Outcome.Failed(retryAt, retry = true, error = "x".repeat(5_000)))
        val behind = kit.claim(spec("other"))
        claims.broken = true
        completions.complete(behind, Outcome.Succeeded(null))
        claims.broken = false
        assertEquals(2, completions.pending())
        completions.flush(storeReachable = true)
        assertEquals(JobStatus.DONE, kit.store.find("c", "other")?.status)
        assertEquals(1, completions.pending())
    }

    @Test
    fun `a failure the store refuses even when short is kept and never dropped`() {
        claims.broken = true
        completions.complete(kit.claim(), Outcome.Failed(retryAt, retry = true, error = "x"))
        flushTimes(longOutage, reachable = true)
        assertEquals(1, completions.pending())
        assertTrue(recorder.events.count { it == "storeError:complete" } > longOutage)
        claims.broken = false
        completions.flush(storeReachable = true)
        assertEquals(0, completions.pending())
    }
}
