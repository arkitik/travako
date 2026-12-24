package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** A connection that fails in the middle of a store call (spec edge case) on every database. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ConnectionLossScenarios(
    target: TestTarget,
    strategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) : ScenarioBase(target, strategy) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }
    private val other by lazy { store() }

    /** Builds both stores (and the schema) before a hook is set, so that the hook sees only the call under test. */
    private fun warm() {
        node
        other
    }

    private fun statuses() = other.list("c", io.arkitik.travako.JobFilter()).associate { it.spec.key to it.status }

    @Test
    fun `a connection lost at the first claim leaves no job running and a later claim wins it once`() {
        warm()
        node.upsertJob(job("a"))
        hooked.dropConnectionAt(matches = ::isClaimUpdate)
        assertFailsWith<StoreFailure> { node.claimDue(request()) }
        val row = other.find("c", "a")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertNull(row.owner)
        assertEquals(listOf("a"), other.claimDue(request(runner = "r2")).claims.map { it.job.spec.key })
        assertEquals(emptyList(), other.claimDue(request(runner = "r3")).claims)
    }

    @Test
    fun `a connection lost after some jobs were won returns those and leaves the rest waiting`() {
        onlyPortable()
        warm()
        listOf("a", "b", "c").forEachIndexed { i, key ->
            node.upsertJob(job(key, at = clock.instant().minusSeconds(10L - i)))
        }
        var updates = 0
        hooked.dropConnectionAt { isClaimUpdate(it) && ++updates >= SECOND }
        val claims = node.claimDue(request()).claims
        assertEquals(listOf("a"), claims.map { it.job.spec.key })
        assertEquals(mapOf("a" to JobStatus.RUNNING, "b" to JobStatus.WAITING, "c" to JobStatus.WAITING), statuses())
    }

    @Test
    fun `a connection lost during a skip-locked claim rolls it back and leaves every job waiting`() {
        onlySkipLocked()
        warm()
        listOf("a", "b").forEach { node.upsertJob(job(it)) }
        hooked.dropConnectionAt(matches = ::isClaimUpdate)
        assertFailsWith<StoreFailure> { node.claimDue(request()) }
        assertEquals(mapOf("a" to JobStatus.WAITING, "b" to JobStatus.WAITING), statuses())
    }

    @Test
    fun `a connection lost on the read back after the claim still returns the won jobs`() {
        warm()
        node.upsertJob(job("a"))
        var claimed = false
        hooked.dropConnectionAt { sql ->
            val select = sql.lowercase().startsWith("select")
            if (isClaimUpdate(sql)) claimed = true
            claimed && select
        }
        val claims = node.claimDue(request()).claims
        assertEquals(listOf("a"), claims.map { it.job.spec.key })
        assertEquals(JobStatus.RUNNING, claims.single().job.status)
        assertEquals("r1", claims.single().job.owner)
        assertEquals(claims.single().fence, other.find("c", "a")!!.version)
    }

    @Test
    fun `a lost reply to the commit of the claim still returns the won job`() {
        warm()
        node.upsertJob(job("a"))
        hooked.loseCommitReplyAfter(::isClaimUpdate)
        val claims = node.claimDue(request()).claims
        assertEquals(listOf("a"), claims.map { it.job.spec.key })
        val row = other.find("c", "a")!!
        assertEquals(JobStatus.RUNNING, row.status)
        assertEquals("r1", row.owner)
        assertEquals(claims.single().fence, row.version)
    }

    @Test
    fun `a connection that cannot be had between the read and the insert of an upsert is a store failure`() {
        warm()
        hooked.failConnections(skip = 1, times = MANY)
        val error = assertFailsWith<StoreFailure> { node.upsertJob(job("a")) }
        assertTrue(error.message.orEmpty().isNotEmpty())
        assertEquals(emptyMap(), statuses())
    }

    private companion object {
        const val SECOND = 2
        const val MANY = 10
    }
}

internal class H2ConnectionLossScenarios : ConnectionLossScenarios(H2Target())
internal class PostgresConnectionLossScenarios : ConnectionLossScenarios(POSTGRES)
internal class MysqlConnectionLossScenarios : ConnectionLossScenarios(MYSQL)
internal class OracleConnectionLossScenarios : ConnectionLossScenarios(ORACLE)
internal class PostgresSkipLockedConnectionLossScenarios : ConnectionLossScenarios(POSTGRES, ClaimStrategy.SKIP_LOCKED)
internal class MysqlSkipLockedConnectionLossScenarios : ConnectionLossScenarios(MYSQL, ClaimStrategy.SKIP_LOCKED)
internal class OracleSkipLockedConnectionLossScenarios : ConnectionLossScenarios(ORACLE, ClaimStrategy.SKIP_LOCKED)
