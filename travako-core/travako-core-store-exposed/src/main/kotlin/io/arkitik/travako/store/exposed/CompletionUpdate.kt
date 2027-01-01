package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import java.time.Instant

/**
 * The row after a fenced `complete` (data-model.md state transitions); the store writes it with a conditional update.
 * The error text is trimmed to the column size (`JobRecord.lastError`) and loses its NULs, which PostgreSQL refuses.
 */
internal object CompletionUpdate {
    fun apply(job: JobRecord, claim: Claim, outcome: Outcome, now: Instant): JobRecord {
        val base = job.copy(owner = null, leaseUntil = null, updatedAt = now)
        // A schedule change during the run left its first fire on the row; it wins over the old schedule's next fire.
        val rescheduled = job.nextFireAt != claim.job.nextFireAt
        val next = when (outcome) {
            is Outcome.Succeeded -> finished(base, outcome.next, JobStatus.DONE).copy(lastFireAt = claim.scheduledAt)
            is Outcome.Failed -> failed(base, outcome, claim)
            is Outcome.Skipped -> finished(base, outcome.next, JobStatus.DONE)
            Outcome.Released -> base.copy(status = JobStatus.WAITING)
            Outcome.Interrupted -> (if (rescheduled) base else started(base)).copy(status = JobStatus.WAITING)
        }
        val kept = if (rescheduled) rescheduledRow(next, job, now) else next
        return pauseIfRequested(kept)
    }

    /** On a first try, records that the fire was started (see [Outcome.Interrupted]). */
    private fun started(job: JobRecord): JobRecord =
        if (job.attempt == 0) job.copy(lastFireAt = job.nextFireAt) else job

    /** A new fire time that passed while the old run held the row is due now, so it is not a misfire. */
    private fun rescheduledRow(next: JobRecord, job: JobRecord, now: Instant): JobRecord =
        next.copy(status = JobStatus.WAITING, nextFireAt = job.nextFireAt?.let { maxOf(it, now) }, attempt = 0)

    private fun finished(job: JobRecord, next: NextFire?, whenNone: JobStatus): JobRecord =
        if (next == null) {
            job.copy(status = whenNone, nextFireAt = null, attempt = 0, lastError = null)
        } else {
            job.copy(status = JobStatus.WAITING, nextFireAt = next.at, attempt = 0, lastError = null)
        }

    private fun failed(job: JobRecord, outcome: Outcome.Failed, claim: Claim): JobRecord {
        val error = outcome.error?.replace("\u0000", "")?.take(ERROR_LENGTH)
        val base = job.copy(lastError = error, lastFireAt = claim.scheduledAt)
        val next = outcome.next
        return when {
            next == null -> base.copy(status = JobStatus.FAILED, nextFireAt = null, attempt = 0)
            outcome.retry -> base.copy(status = JobStatus.WAITING, nextFireAt = next.at, attempt = job.attempt + 1)
            else -> base.copy(status = JobStatus.WAITING, nextFireAt = next.at, attempt = 0)
        }
    }

    private fun pauseIfRequested(job: JobRecord): JobRecord =
        if (job.pauseRequested && job.status == JobStatus.WAITING) {
            job.copy(status = JobStatus.PAUSED, pauseRequested = false)
        } else {
            job.copy(pauseRequested = false)
        }
}
