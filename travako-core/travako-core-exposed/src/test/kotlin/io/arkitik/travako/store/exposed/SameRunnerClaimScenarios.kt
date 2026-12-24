package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/**
 * Recovery after a failed claim adopts only what this very call won: a job that another claim of the same runner
 * won (in the same millisecond, or while this one ran) is never returned twice.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class SameRunnerClaimScenarios(
    target: TestTarget,
    strategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) : ScenarioBase(target, strategy) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }
    private val other by lazy { store() }

    private fun warm() {
        node
        other
    }

    @Test
    fun `a failed claim does not return a job that an earlier claim of the same runner returned`() {
        warm()
        node.upsertJob(job("a", at = clock.instant().minusSeconds(2)))
        node.upsertJob(job("b", at = clock.instant().minusSeconds(1)))
        assertEquals(listOf("a"), node.claimDue(request(limit = 1)).claims.map { it.job.spec.key })
        hooked.dropConnectionAt(matches = ::isClaimUpdate)
        assertFailsWith<StoreFailure> { node.claimDue(request()) }
        assertEquals(JobStatus.WAITING, other.find("c", "b")!!.status)
    }

    @Test
    fun `two overlapping claims of one runner never both return the same job`() {
        onlyPortable()
        warm()
        node.upsertJob(job("a"))
        val inner = mutableListOf<String>()
        hooked.before(::isClaimUpdate) {
            val second = kotlin.concurrent.thread {
                inner += node.claimDue(request()).claims.map { it.job.spec.key }
            }
            second.join(OVERLAP_MILLIS)
            throw java.sql.SQLException("connection lost (test)", "08006")
        }
        assertFailsWith<StoreFailure> { node.claimDue(request()) }
        Thread.sleep(OVERLAP_MILLIS)
        assertEquals(listOf("a"), inner)
        assertEquals("r1", other.find("c", "a")!!.owner)
    }

    @Test
    fun `a claim that loses its update to another claim of the same runner returns nothing`() {
        onlyPortable()
        warm()
        node.upsertJob(job("a"))
        hooked.before(::isClaimUpdate) {
            assertEquals(listOf("a"), node.claimDue(request()).claims.map { it.job.spec.key })
        }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        assertEquals(JobStatus.RUNNING, other.find("c", "a")!!.status)
    }

    private companion object {
        const val OVERLAP_MILLIS = 500L
    }
}

internal class H2SameRunnerClaimScenarios : SameRunnerClaimScenarios(H2Target())
internal class PostgresSameRunnerClaimScenarios : SameRunnerClaimScenarios(POSTGRES)
internal class MysqlSameRunnerClaimScenarios : SameRunnerClaimScenarios(MYSQL)
internal class OracleSameRunnerClaimScenarios : SameRunnerClaimScenarios(ORACLE)
internal class PostgresSkipLockedSameRunnerClaimScenarios :
    SameRunnerClaimScenarios(POSTGRES, ClaimStrategy.SKIP_LOCKED)
internal class MysqlSkipLockedSameRunnerClaimScenarios : SameRunnerClaimScenarios(MYSQL, ClaimStrategy.SKIP_LOCKED)
internal class OracleSkipLockedSameRunnerClaimScenarios : SameRunnerClaimScenarios(ORACLE, ClaimStrategy.SKIP_LOCKED)
