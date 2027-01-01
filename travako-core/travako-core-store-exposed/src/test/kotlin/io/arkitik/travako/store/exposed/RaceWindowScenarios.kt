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
) : ScenarioBase(target) {
    private val hooked by lazy { HookedDataSource(target.dataSource) }
    private val node by lazy { store(source = hooked) }
    private val other by lazy { store() }
    private val later get() = clock.instant().plus(Duration.ofHours(1))

    @Test
    fun `a replaced job is not claimed at its old fire time`() {
        node.upsertJob(job("a"))
        hooked.before(::isClaimUpdate) { other.upsertJob(job("a", at = later)) }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        val row = other.find("c", "a")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(later, row.nextFireAt)
    }

    @Test
    fun `a job whose spec is replaced is not claimed on the stale read`() {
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
        node.upsertJob(job("a"))
        hooked.before(::isClaimUpdate) {
            other.deleteJob("c", "a")
            other.upsertJob(job("a", at = later))
        }
        assertEquals(emptyList(), node.claimDue(request()).claims)
        assertEquals(JobStatus.WAITING, other.find("c", "a")!!.status)
    }

    @Test
    fun `a job created again meanwhile at the same fire time is not claimed on the stale read`() {
        node.upsertJob(job("a"))
        val at = node.find("c", "a")!!.nextFireAt!!
        hooked.before(::isClaimUpdate) {
            other.deleteJob("c", "a")
            clock.advance(Duration.ofMillis(1))
            other.upsertJob(job("a", at = at))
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
    fun `a pause requested while the job is released is not lost`() {
        node.upsertJob(job("a"))
        node.claimDue(request())
        clock.advance(Duration.ofMinutes(1))
        hooked.before({ it.startsWith("UPDATE", true) }) { assertTrue(other.setPaused("c", "a", true)) }
        assertEquals(1, node.reclaimExpired("c"))
        assertEquals(JobStatus.PAUSED, other.find("c", "a")!!.status)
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
}

internal class H2RaceWindowScenarios : RaceWindowScenarios(H2Target())
internal class PostgresRaceWindowScenarios : RaceWindowScenarios(POSTGRES)
internal class MysqlRaceWindowScenarios : RaceWindowScenarios(MYSQL)
internal class OracleRaceWindowScenarios : RaceWindowScenarios(ORACLE)
