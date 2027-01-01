package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.RunnerInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Duration

/** A pause requested during a run applies however the run ends, and only once (rule 17). */
abstract class PauseReleaseContract : StoreContract() {
    private val runner get() = RunnerInfo(CLUSTER, "r1", "h", clock.instant(), "t")
    private val later get() = NextFire(clock.instant().plus(Duration.ofMinutes(5)))

    /** Every way a store takes a job from its runner; each releases one job. */
    private val releases: Map<String, () -> Unit> = mapOf(
        "reclaim" to {
            clock.advance(LEASE.plusSeconds(1))
            assertEquals(1, store.reclaimExpired(CLUSTER))
        },
        "deregister" to { assertEquals(1, store.deregisterRunner(CLUSTER, "r1")) },
        "register again" to { store.registerRunner(runner) },
    )

    private fun running(key: String): Claim {
        store.registerRunner(runner)
        store.add(key, clock.instant())
        return claimed().single { it.job.spec.key == key }
    }

    private fun assertState(expected: JobStatus, key: String) {
        assertEquals(expected, store.row(key).status, key)
        assertFalse(store.row(key).pauseRequested, "$key keeps its request")
    }

    @Test
    fun `a release pauses a job whose pause was requested and keeps its fire`() {
        releases.forEach { (name, release) ->
            val fire = running(name).scheduledAt
            store.setPaused(CLUSTER, name, true)
            release()
            assertState(JobStatus.PAUSED, name)
            assertEquals(fire to fire, store.row(name).let { it.nextFireAt to it.lastFireAt })
            assertEquals(null, store.row(name).owner)
        }
    }

    @Test
    fun `a release without a request or with a withdrawn one leaves the job waiting`() {
        releases.forEach { (name, release) ->
            running(name)
            store.setPaused(CLUSTER, name, true)
            store.setPaused(CLUSTER, name, false)
            release()
            assertState(JobStatus.WAITING, name)
            store.deleteJob(CLUSTER, name)
        }
    }

    @Test
    fun `a job paused by a release runs again after resume and is not paused a second time`() {
        running("a")
        store.setPaused(CLUSTER, "a", true)
        store.deregisterRunner(CLUSTER, "r1")
        assertTrue(store.claimDue(BASE_REQUEST).claims.isEmpty())
        assertTrue(store.setPaused(CLUSTER, "a", false))
        assertTrue(store.complete(claimed().single(), Outcome.Succeeded(later)))
        assertState(JobStatus.WAITING, "a")
    }

    @Test
    fun `a completion pauses a job that has a next fire and ends one that has none`() {
        val outcomes = mapOf(
            Outcome.Succeeded(later) to JobStatus.PAUSED,
            Outcome.Failed(later, retry = true, error = "x") to JobStatus.PAUSED,
            Outcome.Skipped(later) to JobStatus.PAUSED,
            Outcome.Succeeded(null) to JobStatus.DONE,
            Outcome.Failed(null, retry = false, error = "x") to JobStatus.FAILED,
        )
        outcomes.entries.forEachIndexed { index, (outcome, expected) ->
            val claim = running("j$index")
            store.setPaused(CLUSTER, "j$index", true)
            assertTrue(store.complete(claim, outcome))
            assertState(expected, "j$index")
        }
    }
}
