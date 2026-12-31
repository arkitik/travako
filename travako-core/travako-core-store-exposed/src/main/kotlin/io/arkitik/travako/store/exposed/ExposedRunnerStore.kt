package io.arkitik.travako.store.exposed

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.RunningRow
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

private const val REGISTER_ATTEMPTS = 2
internal const val UP = "UP"
internal const val DOWN = "DOWN"

/** The [RunnerStore] role over `travako_runner` (observation) and the leases in `travako_job`. */
internal class ExposedRunnerStore(
    private val tx: Transactions,
    tables: Tables,
    private val clock: StoreClock,
) : RunnerStore {
    private val runners = tables.runners
    private val jobs = tables.jobs

    /**
     * The runner row is taken over by one conditional update (same host, or the old node is down or silent), so that
     * two nodes registering one id at once cannot both succeed whatever the isolation level. If the id is not there,
     * it is inserted; the loser of a concurrent insert looks again and meets the winner's row. The update, the check
     * and the insert are separate transactions: an update that finds no row and an insert in one transaction make
     * two nodes deadlock on MySQL, and the store does not retry a deadlock.
     */
    override fun registerRunner(runner: RunnerInfo) {
        repeat(REGISTER_ATTEMPTS) {
            if (tx.run { takeOverAndRelease(runner) }) return
            if (tx.run { exists(runner) }) {
                throw DuplicateRunnerId("runner id ${runner.runnerId} is in use by another host")
            }
            if (tx.orNullOnConflict { insertRunner(runner); true } != null) return
        }
        throw DuplicateRunnerId("runner id ${runner.runnerId} is being registered by another node")
    }

    private fun takeOverAndRelease(runner: RunnerInfo): Boolean {
        if (!takeOver(runner)) return false
        releaseJobsOf(runner.cluster, runner.runnerId)
        return true
    }

    private fun exists(runner: RunnerInfo) =
        runners.selectAll().where { named(runner.cluster, runner.runnerId) }.any()

    private fun takeOver(runner: RunnerInfo): Boolean {
        val now = clock.now()
        val free = (runners.host eq runner.host) or (runners.state neq UP) or
                (runners.lastHeartbeat less now.minus(runner.aliveWithin))
        return runners.update({ named(runner.cluster, runner.runnerId) and free }) {
            it[host] = runner.host
            it[state] = UP
            it[startedAt] = runner.startedAt
            it[lastHeartbeat] = now
            it[version] = runner.version
        } > 0
    }

    private fun insertRunner(runner: RunnerInfo) {
        runners.insert {
            it[cluster] = runner.cluster
            it[runnerId] = runner.runnerId
            it[host] = runner.host
            it[state] = UP
            it[startedAt] = runner.startedAt
            it[lastHeartbeat] = clock.now()
            it[version] = runner.version
        }
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult = tx.run {
        val known = runners.update({ named(cluster, runnerId) }) {
            it[state] = UP
            it[lastHeartbeat] = clock.now()
        } > 0
        if (!known) return@run HeartbeatResult(0, false)
        val extended = jobs.idsWhere((jobs.cluster eq cluster) and jobs.heldBy(runnerId)).sumOf { ids ->
            jobs.update({ jobs.heldBy(runnerId) and (jobs.id inList ids) }) { it[this.leaseUntil] = leaseUntil }
        }
        HeartbeatResult(extended, true)
    }

    override fun runningOf(cluster: String, runnerId: String): List<RunningRow> = tx.run {
        jobs.select(jobs.jobKey, jobs.version, jobs.createdAt)
            .where { (jobs.cluster eq cluster) and jobs.heldBy(runnerId) }
            .map { RunningRow(it[jobs.jobKey], it[jobs.version], it[jobs.createdAt]) }
    }

    override fun deregisterRunner(cluster: String, runnerId: String): Int = tx.run {
        runners.update({ named(cluster, runnerId) }) { it[state] = DOWN }
        releaseJobsOf(cluster, runnerId)
    }

    private fun releaseJobsOf(cluster: String, runnerId: String): Int =
        jobs.release((jobs.cluster eq cluster) and jobs.heldBy(runnerId), jobs.heldBy(runnerId), clock.now())

    private fun named(cluster: String, runnerId: String) =
        (runners.cluster eq cluster) and (runners.runnerId eq runnerId)
}
