package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.UpsertResult
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant
import java.time.temporal.ChronoUnit
import java.util.UUID

private const val ATTEMPTS = 5

/** Moving a job from [next] onto the time of its [last] fire is a new fire, not an interrupted one. */
internal fun movesToLastFire(next: Instant?, last: Instant?, to: Instant): Boolean {
    val at = to.truncatedTo(ChronoUnit.MILLIS)
    return next != at && last == at
}

/** `upsertJob`: insert a new job, or change an existing one by [OnConflict] (store-spi rules 10 and 12). */
internal class JobUpserts(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val clock: StoreClock,
) {
    private val repairs = JobRepairs(tx, jobs, mapper, clock)

    fun upsert(job: NewJob): UpsertResult {
        repeat(ATTEMPTS) {
            val existing = find(job)
            val result = when {
                existing != null -> change(existing, job)
                repairs.exists(job) -> repairs.repair(job)?.let { repaired -> UpsertResult(repaired, false) }
                else -> create(job)
            }
            if (result != null) return result
        }
        throw StoreFailure("job '${job.spec.key}' kept changing during upsert")
    }

    private fun find(job: NewJob): JobRecord? = tx.run {
        jobs.selectAll().where { (jobs.cluster eq job.cluster) and (jobs.jobKey eq job.spec.key) }
            .singleOrNull()?.let { mapper.recordOrNull(it) }
    }

    /** Null means "look again": a concurrent insert won the unique key. */
    private fun create(job: NewJob): UpsertResult? {
        val record = fresh(job)
        if (job.onConflict == OnConflict.UPDATE_SPEC) return UpsertResult(record, false)
        val inserted = tx.orNullOnConflict {
            jobs.insert { mapper.fillNew(it, UUID.randomUUID().toString(), record) }
            record
        }
        return inserted?.let { UpsertResult(it, true) }
    }

    /** Times are stored as epoch milliseconds, so the record that is returned has milliseconds too. */
    private fun fresh(job: NewJob): JobRecord {
        val now = clock.now().truncatedTo(ChronoUnit.MILLIS)
        return JobRecord(
            cluster = job.cluster, spec = job.spec, status = JobStatus.WAITING, pauseRequested = false,
            nextFireAt = job.nextFireAt.truncatedTo(ChronoUnit.MILLIS), lastFireAt = null, owner = null,
            leaseUntil = null, version = 0, attempt = 0, lastError = null, createdAt = now, updatedAt = now,
        )
    }

    /** Null means "look again": the row was claimed or deleted while it was being changed. */
    private fun change(existing: JobRecord, job: NewJob): UpsertResult? {
        if (job.onConflict == OnConflict.KEEP) return UpsertResult(existing, false)
        val replaceState = job.onConflict == OnConflict.UPDATE && existing.status != JobStatus.RUNNING
        val changed = if (replaceState) replaceAll(existing, job) else replaceSpec(existing, job)
        return if (changed) find(job)?.let { UpsertResult(it, false) } else null
    }

    /**
     * Replaces the spec of the row as it was read. The version stays (store-spi rule 12: the state is untouched); a
     * claim that read the old handler cannot win the row, because its update names the handler it read.
     */
    private fun replaceSpec(existing: JobRecord, job: NewJob): Boolean = tx.run {
        jobs.update({ unchanged(existing) }) {
            mapper.fill(it, job.spec, job.keepParams)
            if (reschedulesRun(existing, job)) {
                it[nextFireAt] = job.nextFireAt
                it[attempt] = 0
            }
            it[updatedAt] = clock.now()
        } > 0
    }

    /** A changed schedule leaves its first fire on the running row, which `complete` then keeps (rule 15). */
    private fun reschedulesRun(existing: JobRecord, job: NewJob): Boolean = job.onConflict == OnConflict.UPDATE &&
            existing.status == JobStatus.RUNNING &&
            ScheduleColumns.of(existing.spec.schedule) != ScheduleColumns.of(job.spec.schedule)

    private fun replaceAll(existing: JobRecord, job: NewJob): Boolean = tx.run {
        val status = if (existing.status == JobStatus.PAUSED) JobStatus.PAUSED else JobStatus.WAITING
        jobs.update({ unchanged(existing) }) {
            mapper.fill(it, job.spec, job.keepParams)
            it[this.status] = status.name
            it[nextFireAt] = job.nextFireAt
            if (movesToLastFire(existing.nextFireAt, existing.lastFireAt, job.nextFireAt)) it[lastFireAt] = null
            it[attempt] = 0
            it[version] = version + 1
            it[updatedAt] = clock.now()
        } > 0
    }

    /**
     * The row is still in the status that was read. The version is not compared: the version is raised by the update
     * itself, so concurrent upserts of one key do not make each other retry; only a claim or a pause switch does.
     */
    private fun unchanged(existing: JobRecord) =
        (jobs.cluster eq existing.cluster) and (jobs.jobKey eq existing.spec.key) and
                (jobs.status eq existing.status.name)
}
