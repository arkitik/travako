package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.Outcome
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Writes of other nodes that land exactly between the read and the write of one store call, placed there with a
 * [HookedDataSource] so that they do not depend on luck. They run on every database with the portable claim.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RaceWindowScenarios(
    target: TestTarget,
    strategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) : ScenarioBase(target, strategy) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }
    private val other by lazy { store() }
    private val later get() = clock.instant().plus(Duration.ofHours(1))

    @Test
    fun `a replaced job is not claimed at its old fire time`() {
        onlyPortable()
        node.upsertJob(job("a"))
        hooked.before(::isClaimUpdate) { other.upsertJob(job("a", at = later)) }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        val row = other.find("c", "a")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(later, row.nextFireAt)
    }

    @Test
    fun `a job whose spec is replaced is not claimed on the stale read`() {
        onlyPortable()
        node.upsertJob(job("a"))
        val changed = job("a").spec.copy(handler = "other")
        val replace = job("a").copy(spec = changed, onConflict = OnConflict.UPDATE_SPEC)
        hooked.before(::isClaimUpdate) { other.upsertJob(replace) }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        assertEquals("other", other.find("c", "a")!!.spec.handler)
        clock.advance(Duration.ofSeconds(1))
    }

    @Test
    fun `a job that is deleted and created again meanwhile is not claimed at the old fire time`() {
        onlyPortable()
        node.upsertJob(job("a"))
        hooked.before(::isClaimUpdate) {
            other.deleteJob("c", "a")
            other.upsertJob(job("a", at = later))
        }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        assertEquals(JobStatus.WAITING, other.find("c", "a")!!.status)
    }

    @Test
    fun `a pause requested while a run completes is not lost`() {
        node.upsertJob(job("a"))
        val claim = node.claimDue(request()).claims.single()
        hooked.before(::isCompleteUpdate) { assertTrue(other.setPaused("c", "a", true)) }
        assertTrue(node.complete(claim, Outcome.Succeeded(NextFire(later))))
        val row = other.find("c", "a")!!
        assertEquals(JobStatus.PAUSED, row.status)
        assertEquals(false, row.pauseRequested)
    }

    @Test
    fun `a resume requested while a run completes is not lost`() {
        node.upsertJob(job("a"))
        val claim = node.claimDue(request()).claims.single()
        assertTrue(other.setPaused("c", "a", true))
        hooked.before(::isCompleteUpdate) { other.setPaused("c", "a", false) }
        assertTrue(node.complete(claim, Outcome.Succeeded(NextFire(later))))
        assertEquals(JobStatus.WAITING, other.find("c", "a")!!.status)
    }

    @Test
    fun `a write to a job locked by a skip-locked claim waits for the claim and cannot make it stale`() {
        onlySkipLocked()
        node.upsertJob(job("a"))
        val writer = java.util.concurrent.Executors.newSingleThreadExecutor()
        var write: java.util.concurrent.Future<*>? = null
        hooked.before(::isClaimUpdate) {
            write = writer.submit { other.upsertJob(job("a", at = later)) }
            Thread.sleep(WAIT_MS)
            assertTrue(!write!!.isDone, "the write did not wait for the locked row")
        }
        assertEquals(listOf("a"), node.claimDue(request()).claims.map { it.job.spec.key })
        write!!.get(TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS)
        writer.shutdown()
        assertEquals(JobStatus.RUNNING, other.find("c", "a")!!.status)
    }

    private companion object {
        const val WAIT_MS = 500L
        const val TIMEOUT_SECONDS = 30L
    }
}

internal class H2RaceWindowScenarios : RaceWindowScenarios(H2Target())
internal class PostgresRaceWindowScenarios : RaceWindowScenarios(POSTGRES)
internal class MysqlRaceWindowScenarios : RaceWindowScenarios(MYSQL)
internal class OracleRaceWindowScenarios : RaceWindowScenarios(ORACLE)
internal class PostgresSkipLockedRaceWindowScenarios : RaceWindowScenarios(POSTGRES, ClaimStrategy.SKIP_LOCKED)
internal class MysqlSkipLockedRaceWindowScenarios : RaceWindowScenarios(MYSQL, ClaimStrategy.SKIP_LOCKED)
internal class OracleSkipLockedRaceWindowScenarios : RaceWindowScenarios(ORACLE, ClaimStrategy.SKIP_LOCKED)
