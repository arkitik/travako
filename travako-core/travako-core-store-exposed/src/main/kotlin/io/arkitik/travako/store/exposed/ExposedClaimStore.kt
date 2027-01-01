package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.CompletedJob
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import org.slf4j.LoggerFactory
import java.time.Instant

private const val COMPLETE_ATTEMPTS = 5

/** The [ClaimStore] role: the winner takes the jobs (rules 1 and 3), complete is a fenced update. */
internal class ExposedClaimStore(
    private val tx: Transactions,
    private val mapper: JobRowMapper,
    private val clock: StoreClock,
    private val winner: PortableWinner,
) : ClaimStore {
    private val jobs = mapper.jobs
    private val log = LoggerFactory.getLogger(ExposedClaimStore::class.java)

    private class Stored(val id: String, val record: JobRecord)

    override fun claimDue(request: ClaimRequest): ClaimResult {
        val won = winner.win(request, clock.now())
        return ClaimResult(fresh(won.rows, request), won.nextWake)
    }

    /**
     * The claimed rows as they are now (a spec update may have landed since the candidates were read). The jobs are
     * already won, so a failure of this read must not lose them: the rows that were read are used instead, with the
     * owner and version the claim update gave them. Otherwise the row would stay RUNNING for this runner, its lease
     * extended by every heartbeat, and no one would run it.
     */
    private fun fresh(won: List<JobRecord>, request: ClaimRequest): List<Claim> {
        if (won.isEmpty()) return emptyList()
        val rows = try {
            reread(won.map { it.spec.key }, request)
        } catch (e: StoreFailure) {
            log.warn("Could not read the claimed jobs back, using the rows read before the claim: {}", e.message)
            emptyMap()
        }
        return won.map { claim(it, rows[it.spec.key], request) }
    }

    private fun reread(keys: List<String>, request: ClaimRequest): Map<String, JobRecord> = tx.run {
        jobs.selectAll().where { (jobs.cluster eq request.cluster) and (jobs.jobKey inList keys) }
            .mapNotNull { mapper.recordOrNull(it) }
    }.associateBy { it.spec.key }

    private fun claim(read: JobRecord, current: JobRecord?, request: ClaimRequest): Claim {
        val fence = read.version + 1
        // The claimed due time stays: `complete` compares the row with it to see a reschedule made since.
        val row = current?.takeIf { it.version == fence && it.owner == request.runnerId }
            ?.copy(nextFireAt = read.nextFireAt)
            ?: read.copy(status = JobStatus.RUNNING, owner = request.runnerId, version = fence)
        return Claim(row, fireTime(read), fence)
    }

    /** The fire time of a retry is the one of its first try, not the backed-off due time (store-spi rule 13). */
    private fun fireTime(read: JobRecord): Instant {
        val due = checkNotNull(read.nextFireAt) { "a claimed job has a fire time" }
        return if (read.attempt > 0) read.lastFireAt ?: due else due
    }

    /**
     * Stores the outcome. The new state is computed from the row that was read, so the update only applies while that
     * row is unchanged in what the outcome depends on (owner, version, pause request, spec and any other change show
     * in `updated_at`); if a pause request or a spec change landed meanwhile, the row is read again (rule 11). The
     * update finds the row by primary key only, so that it locks the row before any index, like the heartbeat.
     */
    override fun complete(claim: Claim, outcome: Outcome): Boolean {
        repeat(COMPLETE_ATTEMPTS) {
            val row = tx.run {
                jobs.selectAll().where { at(claim.job) }.singleOrNull()?.let { Stored(it[jobs.id], mapper.record(it)) }
            }
            if (row == null || !owns(row.record, claim)) return false
            if (write(row, CompletedJob.apply(row.record, claim, outcome, clock.now()), claim)) return true
        }
        throw StoreFailure("job '${claim.job.spec.key}' kept changing while its outcome was stored")
    }

    /** `createdAt` tells a job deleted and created again under the same key from the one that was claimed. */
    private fun owns(row: JobRecord, claim: Claim): Boolean =
        row.status == JobStatus.RUNNING && row.owner == claim.job.owner && row.version == claim.fence &&
                row.createdAt == claim.job.createdAt

    private fun write(stored: Stored, next: JobRecord, claim: Claim): Boolean = tx.run {
        val read = stored.record
        val unchanged = (jobs.id eq stored.id) and (jobs.owner eq claim.job.owner) and (jobs.version eq claim.fence) and
                (jobs.pauseRequested eq flag(read.pauseRequested)) and (jobs.updatedAt eq read.updatedAt) and
                (jobs.createdAt eq read.createdAt) and
                (jobs.nextFireAt eq read.nextFireAt)
        jobs.update({ unchanged }) {
            it[status] = next.status.name
            it[owner] = null
            it[leaseUntil] = null
            it[nextFireAt] = next.nextFireAt
            it[lastFireAt] = next.lastFireAt
            it[attempt] = next.attempt
            // PostgreSQL refuses a NUL.
            it[lastError] = next.lastError?.replace("\u0000", "")?.take(ERROR_LENGTH)
            it[pauseRequested] = flag(next.pauseRequested)
            it[updatedAt] = next.updatedAt
        } > 0
    }

    private fun flag(set: Boolean): Short = if (set) 1 else 0

    private fun at(job: JobRecord) = (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key)
}
