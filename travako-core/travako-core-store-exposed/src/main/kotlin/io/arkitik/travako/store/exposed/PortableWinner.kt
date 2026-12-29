package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private const val READ_ATTEMPTS = 10

/**
 * The claim (design 6.4): read the candidates, then one conditional update per candidate in its own transaction. Only
 * the node whose update still sees the status, version, fire time and handler it read wins the job, on every database
 * and isolation level. If the database fails after some jobs were won, those are returned (the rest stay WAITING).
 * Calls of one store object take turns: a call that finds a job RUNNING for its runner at the next version after a
 * failed update can then be sure that its own update did commit, and not that a second call of the same runner won it.
 */
internal class PortableWinner(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val query: ClaimQuery,
) {
    private val turns = ReentrantLock()

    fun win(request: ClaimRequest, now: Instant): Won = turns.withLock { claimTurn(request, now) }

    private fun claimTurn(request: ClaimRequest, now: Instant): Won {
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

    /**
     * Wins the job only if it is the same row (`createdAt`), still WAITING at the version, fire time and handler
     * read. An update that reports nothing is a loss. If the update fails, the row is read (a re-read, not a retry)
     * to see whether it did commit (a lost reply to the commit): a row that is RUNNING for this runner at the
     * version after the one this call read is ours. Only when that cannot be read either, or says otherwise, does
     * the failure go on.
     */
    private fun take(job: JobRecord, request: ClaimRequest, now: Instant): Boolean {
        return try {
            update(job, request, now)
        } catch (e: StoreFailure) {
            if (committedEarlier(job, request) == true) return true
            throw e
        }
    }

    private fun update(job: JobRecord, request: ClaimRequest, now: Instant): Boolean = tx.run {
        val where = (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key) and
            (jobs.status eq JobStatus.WAITING.name) and (jobs.version eq job.version) and
            (jobs.nextFireAt eq job.nextFireAt) and (jobs.handler eq job.spec.handler) and
            (jobs.createdAt eq job.createdAt)
        markRunning(jobs, where, request, now) > 0
    }

    /** True when the row is RUNNING for this runner at the version the update gives; null when it cannot be read. */
    private fun committedEarlier(job: JobRecord, request: ClaimRequest): Boolean? = try {
        tx.run {
            jobs.selectAll().where { (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key) }.singleOrNull()
                ?.let { it[jobs.status] == JobStatus.RUNNING.name && it[jobs.owner] == request.runnerId &&
                    it[jobs.version] == job.version + 1 && it[jobs.createdAt] == job.createdAt }
        }
    } catch (_: StoreFailure) {
        null
    }
}
