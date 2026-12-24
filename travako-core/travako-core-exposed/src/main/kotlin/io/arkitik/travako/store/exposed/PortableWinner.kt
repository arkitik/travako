package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import java.time.Instant

private const val READ_ATTEMPTS = 10

/**
 * The portable claim: read the candidates, then one conditional update per candidate in its own transaction. Only the
 * node whose update still sees the status, version, fire time and handler it read wins the job, on every database and
 * isolation level. If the database fails after some jobs were won, those are returned (the rest stay WAITING).
 */
internal class PortableWinner(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val query: ClaimQuery,
) : ClaimWinner {
    override fun win(request: ClaimRequest, now: Instant): Won {
        val rows = candidates(request)
        val due = rows.takeWhile { it.nextFireAt?.isAfter(now) == false }.take(maxOf(request.limit, 0))
        val won = mutableListOf<JobRecord>()
        for (job in due) {
            try {
                if (take(job, request, now)) won += job
            } catch (e: StoreFailure) {
                if (won.isEmpty()) throw e
                break
            }
        }
        return Won(won, rows.getOrNull(due.size)?.nextFireAt)
    }

    /** Damaged rows are quarantined as they are met, so the read is repeated and they do not fill the window. */
    private fun candidates(request: ClaimRequest): List<JobRecord> {
        var records = emptyList<JobRecord>()
        repeat(READ_ATTEMPTS) { _ ->
            val raw = tx.run { query.candidates(this, request) }
            records = raw.mapNotNull { mapper.recordOrNull(it) }
            if (records.size == raw.size) return records
        }
        return records
    }

    /** Wins the job only if it is still WAITING at the version, fire time and handler that were read. */
    private fun take(job: JobRecord, request: ClaimRequest, now: Instant): Boolean = tx.run {
        val where = (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key) and
            (jobs.status eq JobStatus.WAITING.name) and (jobs.version eq job.version) and
            (jobs.nextFireAt eq job.nextFireAt) and (jobs.handler eq job.spec.handler)
        markRunning(jobs, where, request, now) > 0
    }
}
