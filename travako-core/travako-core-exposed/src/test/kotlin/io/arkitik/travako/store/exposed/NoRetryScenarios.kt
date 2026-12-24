package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.RunnerInfo
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * The store never retries (owner decision): whatever the failure and whichever call, the first statement is tried
 * once, the caller gets a [StoreFailure], and the loops of the engine try again on their next beat.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class NoRetryScenarios(target: TestTarget) : ScenarioBase(target) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }

    /** SQL state, vendor code: a rollback, a lost connection, a MySQL lock wait timeout, two Oracle deadlocks. */
    private val failures = listOf(
        "40001" to 0, "40003" to 0, "08006" to 0, "HY000" to LOCK_WAIT_TIMEOUT,
        "61000" to ORACLE_DEADLOCK, "72000" to ORACLE_SERIALIZATION,
    )

    private fun calls(): Map<String, () -> Any?> {
        val info = RunnerInfo("c", "r1", "host", Instant.EPOCH, "1")
        node.upsertJob(job("seed"))
        val claim: Claim = node.claimDue(request()).claims.single()
        return mapOf(
            "find" to { node.find("c", "seed") },
            "upsertJob" to { node.upsertJob(job("a")) },
            "claimDue" to { node.claimDue(request()) },
            "complete" to { node.complete(claim, Outcome.Succeeded(null)) },
            "registerRunner" to { node.registerRunner(info) },
            "heartbeat" to { node.heartbeat("c", "r1", Instant.EPOCH) },
            "reclaimExpired" to { node.reclaimExpired("c") },
            "purge" to { node.purge("c", Instant.EPOCH, Instant.EPOCH) },
        )
    }

    @Test
    fun `a failing first statement is tried once and surfaces as a store failure, for every call and failure`() {
        val operations = calls()
        for ((state, code) in failures) {
            for ((name, call) in operations) {
                var statements = 0
                hooked.failEvery(state, code) { statements++; true }
                assertFailsWith<StoreFailure>("$name with $state") { call() }
                assertEquals(1, statements, "$name with SQL state $state was tried $statements times")
            }
        }
    }

    private companion object {
        const val LOCK_WAIT_TIMEOUT = 1205
        const val ORACLE_DEADLOCK = 60
        const val ORACLE_SERIALIZATION = 8177
    }
}

internal class H2NoRetryScenarios : NoRetryScenarios(H2Target())
internal class PostgresNoRetryScenarios : NoRetryScenarios(POSTGRES)
internal class MysqlNoRetryScenarios : NoRetryScenarios(MYSQL)
internal class OracleNoRetryScenarios : NoRetryScenarios(ORACLE)
