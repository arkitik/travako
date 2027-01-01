package io.arkitik.travako.store.exposed

import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.RunnerInfo
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private const val QUEUE_MILLIS = 1_000L
private const val WAIT_SECONDS = 60L
private const val PAIRED_JOBS = 200
private const val MANY_JOBS = 2_000
private const val KEPT_JOBS = 100
private const val RUNNING_JOBS = 5

/**
 * Two store calls that reach one row at once. A third connection holds the row, both calls queue behind it in a known
 * order and it lets go: a call that finds the row through a secondary index then holds what the other one needs next,
 * and MySQL answers with a deadlock. A wait that is too short makes a test pass, never fail.
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class LockOrderScenarios(
    target: TestTarget,
) : ScenarioBase(target) {
    private val node by lazy { store() }
    private val other by lazy { store() }
    private val later get() = clock.instant().plus(Duration.ofHours(1))

    @Test
    fun `two claimers of one job do not deadlock`() {
        repeat(PAIRED_JOBS) { node.upsertJob(job(key(it), at = clock.instant().minusSeconds(1_000L - it / 2))) }
        analyze()
        val claims = queuedBehind(key(0), { node.claimDue(request(limit = 1)) }, {
            other.claimDue(request(limit = 1, runner = "r2"))
        })
        assertEquals(1, claims.toList().sumOf { result -> result.claims.count { it.job.spec.key == key(0) } })
    }

    @Test
    fun `a completion and a heartbeat do not deadlock`() {
        val claims = runningAmongManyFinished()
        val (completed, known) = queuedBehind(key(0), { node.complete(claims.first(), succeeded()) }, {
            other.heartbeat("c", "r1", later)
        })
        assertTrue(completed && known)
        val leases = (0 until RUNNING_JOBS).map { node.find("c", key(it))?.leaseUntil }
        assertEquals(listOf(null) + List(RUNNING_JOBS - 1) { later }, leases)
    }

    @Test
    fun `a completion and a reclaim do not deadlock`() {
        val claims = runningAmongManyFinished()
        clock.advance(Duration.ofHours(1))
        val (completed, reclaimed) = queuedBehind(key(0), { node.complete(claims.first(), succeeded()) }, {
            other.reclaimExpired("c")
        })
        assertTrue(completed)
        assertEquals(RUNNING_JOBS - 1, reclaimed)
    }

    @Test
    fun `a completion and a change of the job do not deadlock`() {
        val claims = runningAmongManyFinished()
        val often = Schedule.every(Duration.ofMinutes(5))
        val (completed, rescheduled) = queuedBehind(key(0), { node.complete(claims[0], succeeded()) }, {
            other.updateSchedule("c", key(0), often, later)
        })
        assertTrue(completed && rescheduled)
        val (alsoCompleted, changed) = queuedBehind(key(1), { node.complete(claims[1], succeeded()) }, {
            other.updateParams("c", key(1), mapOf("p" to "1"))
        })
        assertTrue(alsoCompleted && changed)
        assertEquals(often, node.find("c", key(0))?.spec?.schedule)
        assertEquals(mapOf("p" to "1"), node.find("c", key(1))?.spec?.params)
    }

    private fun key(index: Int) = "j" + index.toString().padStart(5, '0')

    private fun succeeded() = Outcome.Succeeded(NextFire(later))

    /** A few running jobs of runner r1 among many finished ones, so that the status has to be searched. */
    private fun runningAmongManyFinished() = run {
        node.registerRunner(RunnerInfo("c", "r1", "host", clock.instant(), "4"))
        repeat(MANY_JOBS) { node.upsertJob(job(key(it), at = if (it < RUNNING_JOBS) clock.instant() else later)) }
        val claims = node.claimDue(request()).claims.sortedBy { it.job.spec.key }
        target.sql("UPDATE travako_job SET status = 'DONE' WHERE job_key >= '${key(KEPT_JOBS)}'")
        analyze()
        claims
    }

    /** MySQL and PostgreSQL choose the plans from statistics, which are old right after the rows are written. */
    private fun analyze() {
        when (target.name) {
            "MySQL" -> target.sql("ANALYZE TABLE travako_job")
            "PostgreSQL" -> target.sql("ANALYZE travako_job")
        }
    }

    private fun <A, B> queuedBehind(lockedKey: String, first: () -> A, second: () -> B): Pair<A, B> {
        val threads = Executors.newFixedThreadPool(2)
        try {
            val (one, two) = whileLocked(lockedKey) {
                queue(first, threads) to queue(second, threads)
            }
            return one.get(WAIT_SECONDS, TimeUnit.SECONDS) to two.get(WAIT_SECONDS, TimeUnit.SECONDS)
        } finally {
            threads.shutdownNow()
        }
    }

    /** Starts [call] and gives it time to reach the held row. */
    private fun <T> queue(call: () -> T, threads: Executor): CompletableFuture<T> {
        val running = CompletableFuture.supplyAsync(call, threads)
        Thread.sleep(QUEUE_MILLIS)
        return running
    }

    /** By id: a lock taken through `job_key` would make the calls queue on that index, not on the row. */
    private fun <T> whileLocked(lockedKey: String, block: () -> T): T {
        val id = target.scalar("SELECT id FROM travako_job WHERE job_key = '$lockedKey'")
        return target.dataSource.connection.use { holder ->
            holder.autoCommit = false
            holder.createStatement().use { it.executeQuery("SELECT id FROM travako_job WHERE id = '$id' FOR UPDATE") }
            val result = block()
            holder.commit()
            holder.autoCommit = true
            result
        }
    }
}

internal class PostgresLockOrderScenarios : LockOrderScenarios(POSTGRES)
internal class MysqlLockOrderScenarios : LockOrderScenarios(MYSQL)
internal class OracleLockOrderScenarios : LockOrderScenarios(ORACLE)

/**
 * The shape that keeps [LockOrderScenarios] true: an update of normal operation finds its rows by primary key only.
 * The statements are the same on every database, so H2 is enough.
 */
internal class UpdateShapeScenarios : ScenarioBase(H2Target()) {
    private val later get() = clock.instant().plus(Duration.ofHours(1))

    @Test
    fun `the updates of normal operation name their rows by id only`() {
        val statements = mutableListOf<String>()
        val hooked = HookedDataSource(target.dataSource)
        val watched = store(source = hooked)
        watched.registerRunner(RunnerInfo("c", "r1", "host", clock.instant(), "4"))
        repeat(2) { watched.upsertJob(job("j$it")) }
        hooked.before({ statements.add(it); false }) {}
        val claim = watched.claimDue(request()).claims.first()
        watched.complete(claim, Outcome.Succeeded(NextFire(later)))
        watched.heartbeat("c", "r1", later)
        watched.updateSchedule("c", "j0", Schedule.every(Duration.ofMinutes(5)), later)
        watched.updateParams("c", "j0", mapOf("p" to "1"))
        watched.deregisterRunner("c", "r1")
        val updates = statements.map { it.lowercase() }.filter { it.startsWith("update") && "travako_job " in it }
        assertTrue(updates.isNotEmpty())
        updates.forEach { sql ->
            val where = sql.substringAfter(" where ")
            assertFalse("cluster_name" in where || "job_key" in where, sql)
        }
    }
}
