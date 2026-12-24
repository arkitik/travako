package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec
import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.Outcome
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** Damaged rows and size limits (spec edge cases) on every database. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class DamagedRowScenarios(
    target: TestTarget,
    strategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) : ScenarioBase(target, strategy) {
    private val store by lazy { store() }

    private fun damage(key: String) =
        target.sql("UPDATE travako_job SET schedule_expr = 'garbage' WHERE job_key = '$key'")

    @Test
    fun `reading a damaged job reports it by name`() {
        store.upsertJob(job("bad"))
        damage("bad")
        val error = assertFailsWith<StoreFailure> { store.find("c", "bad") }
        assertTrue("c/bad" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `listing and claiming skip a damaged job and go on with the others`() {
        store.upsertJob(job("bad"))
        store.upsertJob(job("good"))
        damage("bad")
        assertEquals(listOf("good"), store.list("c", JobFilter()).map { it.spec.key })
        assertEquals(listOf("good"), store.claimDue(request()).claims.map { it.job.spec.key })
        assertEquals("WAITING", target.scalar("SELECT status FROM travako_job WHERE job_key = 'bad'"))
    }

    @Test
    fun `damaged rows at the head of the candidates do not keep healthy jobs from being claimed`() {
        repeat(DAMAGED) { store.upsertJob(job("bad$it", at = clock.instant().minusSeconds(100L + it))) }
        store.upsertJob(job("good"))
        repeat(DAMAGED) { damage("bad$it") }
        val claimed = store.claimDue(request(limit = 1)).claims.map { it.job.spec.key }
        assertEquals(listOf("good"), claimed)
    }

    @Test
    fun `a damaged row with an old fire time does not keep the next wake time in the past`() {
        store.upsertJob(job("bad", at = clock.instant().minusSeconds(60)))
        store.upsertJob(job("good", at = clock.instant().plusSeconds(600)))
        damage("bad")
        repeat(3) {
            val result = store.claimDue(request())
            assertEquals(emptyList(), result.claims)
            assertEquals(clock.instant().plusSeconds(600), result.nextWakeAt, "call $it")
        }
    }

    @Test
    fun `params over the size limit are rejected on write`() {
        val big = JobSpec("k", "h", Schedule.Once(clock.instant()), mapOf("p" to "x".repeat(ParamsJson.MAX_BYTES)))
        assertFailsWith<InvalidJobSpec> { store.upsertJob(NewJob("c", big, clock.instant())) }
    }

    @Test
    fun `multi-byte params are checked in bytes and come back unchanged`() {
        fun spec(text: String) = JobSpec("k", "h", Schedule.Once(clock.instant()), mapOf("p" to text))
        val tooBig = spec("\u0639".repeat(ParamsJson.MAX_BYTES / 2))
        assertFailsWith<InvalidJobSpec> { store.upsertJob(NewJob("c", tooBig, clock.instant())) }
        val fits = "\u0639".repeat(ParamsJson.MAX_BYTES / 2 - 100)
        store.upsertJob(NewJob("c", spec(fits), clock.instant()))
        assertEquals(fits, store.find("c", "k")?.spec?.params?.get("p"))
    }

    @Test
    fun `many params come back unchanged`() {
        val params = (1..MANY).associate { "key$it" to "v".repeat(VALUE_LENGTH) }
        store.upsertJob(NewJob("c", JobSpec("k", "h", Schedule.Once(clock.instant()), params), clock.instant()))
        assertEquals(params, store.find("c", "k")?.spec?.params)
    }

    @Test
    fun `a long error text is trimmed to the column size on complete`() {
        store.upsertJob(job("a"))
        val claim = store.claimDue(request()).claims.single()
        store.complete(claim, Outcome.Failed(null, false, "e".repeat(ERROR_LENGTH * 2)))
        val row = store.find("c", "a")!!
        assertEquals(JobStatus.FAILED, row.status)
        assertEquals(ERROR_LENGTH, row.lastError?.length)
    }

    private companion object {
        const val DAMAGED = 3
        const val MANY = 500
        const val VALUE_LENGTH = 50
    }
}

internal class H2DamagedRowScenarios : DamagedRowScenarios(H2Target())
internal class PostgresDamagedRowScenarios : DamagedRowScenarios(POSTGRES)
internal class MysqlDamagedRowScenarios : DamagedRowScenarios(MYSQL)
internal class OracleDamagedRowScenarios : DamagedRowScenarios(ORACLE)
internal class PostgresSkipLockedDamagedRowScenarios : DamagedRowScenarios(POSTGRES, ClaimStrategy.SKIP_LOCKED)
internal class MysqlSkipLockedDamagedRowScenarios : DamagedRowScenarios(MYSQL, ClaimStrategy.SKIP_LOCKED)
internal class OracleSkipLockedDamagedRowScenarios : DamagedRowScenarios(ORACLE, ClaimStrategy.SKIP_LOCKED)
