package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.OnConflict
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** Upserting over a row that cannot be read repairs it, and what an upsert returns is what is stored. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class UpsertScenarios(target: TestTarget) : ScenarioBase(target) {
    private val store by lazy { store() }

    private fun damage(key: String) =
        target.sql("UPDATE travako_job SET schedule_expr = 'garbage' WHERE job_key = '$key'")

    private fun damagedJob(conflict: OnConflict): Boolean {
        store.upsertJob(job("a"))
        damage("a")
        val result = store.upsertJob(job("a", at = clock.instant().plusSeconds(5)).copy(onConflict = conflict))
        return !result.created && store.find("c", "a") != null
    }

    @Test
    fun `an upsert with UPDATE repairs a damaged job as a new waiting job`() {
        assertTrue(damagedJob(OnConflict.UPDATE))
        val row = store.find("c", "a")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(clock.instant().plusSeconds(5), row.nextFireAt)
    }

    @Test
    fun `an upsert with UPDATE_SPEC repairs the spec of a damaged job and keeps its state`() {
        store.upsertJob(job("a", at = clock.instant().plusSeconds(77)))
        damage("a")
        store.upsertJob(job("a").copy(onConflict = OnConflict.UPDATE_SPEC))
        assertEquals(clock.instant().plusSeconds(77), store.find("c", "a")!!.nextFireAt)
    }

    @Test
    fun `an upsert with KEEP cannot keep what cannot be read, so it repairs it`() {
        assertTrue(damagedJob(OnConflict.KEEP))
    }

    @Test
    fun `a repaired job is claimed again and leaves the quarantine`() {
        store.upsertJob(job("a"))
        damage("a")
        assertEquals(emptyList(), store.claimDue(request()).claims)
        store.upsertJob(job("a"))
        assertEquals(listOf("a"), store.claimDue(request()).claims.map { it.job.spec.key })
    }

    @Test
    fun `a new job is returned with the milliseconds that are stored`() {
        val at = Instant.parse("2026-01-01T00:00:10.123456789Z")
        val result = store.upsertJob(job("a", at = at))
        assertEquals(Instant.parse("2026-01-01T00:00:10.123Z"), result.job.nextFireAt)
        assertEquals(result.job.nextFireAt, store.find("c", "a")!!.nextFireAt)
        assertNotNull(store.list("c", JobFilter()).singleOrNull())
    }

    @Test
    fun `a job found damaged when it is read back after a claim reaches the shared quarantine`() {
        val hooked = HookedDataSource(target.dataSource)
        val parts = StoreParts(hooked, create, clock.asStoreClock())
        val node = ExposedStore(parts)
        node.upsertJob(job("a"))
        var claimed = false
        hooked.before({ sql ->
            if (isClaimUpdate(sql)) claimed = true
            claimed && sql.lowercase().startsWith("select")
        }) { damage("a") }
        assertEquals(1, node.claimDue(request()).claims.size)
        assertEquals(listOf("a"), parts.damaged.keys("c"))
    }
}

internal class H2UpsertScenarios : UpsertScenarios(H2Target())
internal class PostgresUpsertScenarios : UpsertScenarios(POSTGRES)
internal class MysqlUpsertScenarios : UpsertScenarios(MYSQL)
internal class OracleUpsertScenarios : UpsertScenarios(ORACLE)
