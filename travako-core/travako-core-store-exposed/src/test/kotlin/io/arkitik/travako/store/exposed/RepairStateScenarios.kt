package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * Declaring a job again repairs an unreadable row, but never takes a job away from the node that runs it and never
 * un-pauses it: RUNNING and PAUSED rows get their spec columns back and keep their state, owner, lease and version.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RepairStateScenarios(target: TestTarget) : ScenarioBase(target) {
    private val store by lazy { store() }
    private val modes = listOf(OnConflict.UPDATE, OnConflict.KEEP, OnConflict.UPDATE_SPEC)

    private fun damage(key: String) =
        target.sql("UPDATE travako_job SET schedule_expr = 'garbage' WHERE job_key = '$key'")

    private fun redeclare(key: String, mode: OnConflict) =
        store.upsertJob(job(key, at = clock.instant().plusSeconds(5)).copy(onConflict = mode))

    @Test
    fun `a damaged RUNNING job is repaired in its spec only and no other node can claim it`() {
        for (mode in modes) {
            val key = "run-$mode"
            store.upsertJob(job(key))
            val claim = store.claimDue(request(runner = "r1")).claims.single()
            damage(key)
            val repaired = redeclare(key, mode).job
            assertEquals(JobStatus.RUNNING, repaired.status, "$mode")
            assertEquals("r1", repaired.owner, "$mode")
            assertEquals(claim.fence, repaired.version, "$mode")
            assertEquals(emptyList(), store.claimDue(request(runner = "r2")).claims, "$mode")
        }
    }

    @Test
    fun `a damaged PAUSED job stays paused and is not claimed`() {
        for (mode in modes) {
            val key = "paused-$mode"
            store.upsertJob(job(key))
            store.setPaused("c", key, true)
            damage(key)
            assertEquals(JobStatus.PAUSED, redeclare(key, mode).job.status, "$mode")
            assertEquals(emptyList(), store.claimDue(request()).claims, "$mode")
        }
    }

    @Test
    fun `a damaged DONE or FAILED job is restarted as a waiting job by UPDATE and KEEP, not by UPDATE_SPEC`() {
        for (state in listOf("DONE", "FAILED")) {
            for (mode in modes) {
                val key = "$state-$mode"
                store.upsertJob(job(key))
                target.sql("UPDATE travako_job SET status = '$state' WHERE job_key = '$key'")
                damage(key)
                val expected = if (mode == OnConflict.UPDATE_SPEC) JobStatus.valueOf(state) else JobStatus.WAITING
                assertEquals(expected, redeclare(key, mode).job.status, "$state $mode")
            }
        }
    }

    @Test
    fun `a pause request left on an idle row by an earlier build does not pause the job again`() {
        for (state in listOf(JobStatus.WAITING, JobStatus.PAUSED)) {
            store.upsertJob(job("$state"))
            target.sql("UPDATE travako_job SET status = '$state', pause_requested = 1 WHERE job_key = '$state'")
            store.setPaused("c", "$state", false)
            val claim = store.claimDue(request()).claims.single()
            store.complete(claim, Outcome.Succeeded(NextFire(clock.instant().plusSeconds(60))))
            assertEquals(JobStatus.WAITING, store.find("c", "$state")?.status, "$state")
        }
    }
}

internal class H2RepairStateScenarios : RepairStateScenarios(H2Target())
internal class PostgresRepairStateScenarios : RepairStateScenarios(POSTGRES)
internal class MysqlRepairStateScenarios : RepairStateScenarios(MYSQL)
internal class OracleRepairStateScenarios : RepairStateScenarios(ORACLE)
