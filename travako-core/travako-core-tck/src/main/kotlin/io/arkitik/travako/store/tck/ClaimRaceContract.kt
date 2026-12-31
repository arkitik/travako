package io.arkitik.travako.store.tck

import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.TravakoStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val CALLERS = 8
private const val JOBS = 1000

/** Rounds of the race; raise with `-Dtravako.race.rounds=100` for a long repeat run (SC-002). */
private val ROUNDS = Integer.getInteger("travako.race.rounds", 3).also {
    require(it >= 1) { "travako.race.rounds must be at least 1, not $it" }
}

/** Who claimed each job; a second claim of the same job is a duplicate. */
private class ClaimLog {
    val owners = ConcurrentHashMap<String, String>()
    val duplicates: MutableSet<String> = ConcurrentHashMap.newKeySet()

    fun record(claim: Claim, runner: String) {
        if (owners.put(claim.job.spec.key, runner) != null) duplicates += claim.job.spec.key
    }
}

/** Many callers racing for many due jobs: every job is claimed exactly once (rules 1 and 11). */
abstract class ClaimRaceContract : StoreContract() {
    /**
     * The stores the callers use. They must share the data of [store]. The default is [store] itself; a store whose
     * instances are separate objects over one backing (a database) returns several.
     */
    open fun callerStores(store: TravakoStore): List<TravakoStore> = listOf(store)

    @Test
    fun `every due job is claimed exactly once by eight racing callers`() {
        repeat(ROUNDS) { round ->
            val cluster = "race$round"
            repeat(JOBS) { store.add("job$it", clock.instant(), cluster = cluster) }
            val claimedBy = race(cluster)
            assertEquals(JOBS, claimedBy.size, "every job claimed")
        }
    }

    private fun race(cluster: String): Map<String, String> {
        val stores = callerStores(store)
        val log = ClaimLog()
        val start = CountDownLatch(1)
        val pool = Executors.newFixedThreadPool(CALLERS)
        val done = (0 until CALLERS).map { caller ->
            pool.submit {
                start.await()
                val request = BASE_REQUEST.copy(cluster = cluster, runnerId = "r$caller", limit = BATCH)
                claimAll(stores[caller % stores.size], request) { log.record(it, request.runnerId) }
            }
        }
        start.countDown()
        done.forEach { it.get(1, TimeUnit.MINUTES) }
        pool.shutdownNow()
        assertTrue(log.duplicates.isEmpty(), "claimed twice: ${log.duplicates}")
        return log.owners
    }

    private fun claimAll(target: TravakoStore, request: ClaimRequest, record: (Claim) -> Unit) {
        while (true) {
            val claims = target.claimDue(request).claims
            if (claims.isEmpty()) return
            claims.forEach(record)
        }
    }

    private companion object {
        const val BATCH = 7
    }
}
