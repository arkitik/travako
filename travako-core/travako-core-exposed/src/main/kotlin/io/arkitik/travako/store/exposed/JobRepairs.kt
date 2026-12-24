package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

/**
 * Overwrites a job row that cannot be read, so that declaring the job again repairs it and does not fail on every
 * start. The status decides what may be touched (the status column is read on its own, it is not the damaged one):
 * a RUNNING row belongs to a node that is running it and a PAUSED row to an operator, so for those, and for
 * `UPDATE_SPEC`, only the spec columns are rewritten and the state, owner, lease and version stay (as for a healthy
 * row). Only a WAITING, DONE or FAILED row is rewritten as a new waiting job by `UPDATE` and by `KEEP` (which cannot
 * keep what cannot be read).
 */
internal class JobRepairs(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val clock: StoreClock,
) {
    /** True when the row exists, so that a row that is only unreadable is not inserted again. */
    fun exists(job: NewJob): Boolean = tx.run { jobs.selectAll().where { at(job) }.any() }

    /**
     * The repaired row. Null means "look again": the row vanished, or its status changed between the read of the
     * status and the update (the update names the status it read).
     */
    fun repair(job: NewJob): JobRecord? {
        val status = tx.run { jobs.selectAll().where { at(job) }.singleOrNull()?.get(jobs.status) } ?: return null
        if (!rewrite(job, status)) return null
        mapper.repaired(job.cluster, job.spec.key)
        return tx.run { jobs.selectAll().where { at(job) }.singleOrNull()?.let { mapper.record(it) } }
    }

    private fun rewrite(job: NewJob, status: String): Boolean {
        val restart = job.onConflict != OnConflict.UPDATE_SPEC && status in RESTARTABLE
        return tx.run {
            jobs.update({ at(job) and (jobs.status eq status) }) {
                mapper.fill(it, job.spec)
                it[updatedAt] = clock.now()
                if (restart) restart(it, job)
            } > 0
        }
    }

    private fun restart(it: UpdateBuilder<*>, job: NewJob) {
        it[jobs.status] = JobStatus.WAITING.name
        it[jobs.nextFireAt] = job.nextFireAt
        it[jobs.lastFireAt] = null
        it[jobs.owner] = null
        it[jobs.leaseUntil] = null
        it[jobs.pauseRequested] = 0.toShort()
        it[jobs.attempt] = 0
        it[jobs.lastError] = null
        it[jobs.version] = jobs.version + 1
    }

    private companion object {
        val RESTARTABLE = setOf(JobStatus.WAITING, JobStatus.DONE, JobStatus.FAILED).map { it.name }
    }

    private fun at(job: NewJob) = (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key)
}
