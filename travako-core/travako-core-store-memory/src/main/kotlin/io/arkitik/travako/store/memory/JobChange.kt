package io.arkitik.travako.store.memory

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import java.time.Instant

/** What a management call makes of a row; [InMemoryJobStore] reads and writes the rows. */
internal object JobChange {
    fun created(job: NewJob, now: Instant): JobRecord = JobRecord(
        cluster = job.cluster, spec = job.spec, status = JobStatus.WAITING, pauseRequested = false,
        nextFireAt = job.nextFireAt, lastFireAt = null, owner = null, leaseUntil = null, version = 0,
        attempt = 0, lastError = null, createdAt = now, updatedAt = now,
    )

    /** The row after an upsert: `UPDATE_SPEC` changes the spec only, `UPDATE` may also move the next fire. */
    fun updated(existing: JobRecord, job: NewJob, now: Instant): JobRecord {
        val spec = if (job.keepParams) job.spec.copy(params = existing.spec.params) else job.spec
        if (job.onConflict == OnConflict.UPDATE_SPEC) return existing.copy(spec = spec, updatedAt = now)
        return withFire(existing, spec, job.nextFireAt, now)
    }

    /** The row after its schedule alone was changed. */
    fun rescheduled(existing: JobRecord, schedule: Schedule, nextFireAt: Instant, now: Instant): JobRecord =
        withFire(existing, existing.spec.copy(schedule = schedule), nextFireAt, now)

    /**
     * A RUNNING row keeps its state (rule 10) except that a changed schedule sets its next fire (rule 15), which
     * `complete` then keeps; other rows take the new fire time and become schedulable again.
     */
    private fun withFire(existing: JobRecord, spec: JobSpec, nextFireAt: Instant, now: Instant): JobRecord {
        val withSpec = existing.copy(spec = spec, updatedAt = now)
        if (existing.status == JobStatus.RUNNING) {
            val rescheduled = existing.spec.schedule != spec.schedule
            return if (rescheduled) withSpec.copy(nextFireAt = nextFireAt, attempt = 0) else withSpec
        }
        val status = if (existing.status == JobStatus.PAUSED) JobStatus.PAUSED else JobStatus.WAITING
        // Moving a job onto the time of its last fire is a new fire, not an interrupted one.
        val moved = existing.nextFireAt != nextFireAt
        val lastFireAt = existing.lastFireAt.takeUnless { moved && it == nextFireAt }
        return withSpec.copy(
            status = status, nextFireAt = nextFireAt, lastFireAt = lastFireAt, attempt = 0,
            version = existing.version + 1,
        )
    }

    /**
     * WAITING and PAUSED switch directly; a RUNNING job records the request for the end of the run. Null if nothing
     * changes.
     */
    fun pausedState(job: JobRecord, paused: Boolean): JobRecord? = when {
        job.status == JobStatus.RUNNING -> job.copy(pauseRequested = paused).takeIf { it != job }
        paused && job.status == JobStatus.WAITING -> switched(job, JobStatus.PAUSED)
        !paused && job.status == JobStatus.PAUSED -> switched(job, JobStatus.WAITING)
        else -> null
    }

    private fun switched(job: JobRecord, to: JobStatus): JobRecord =
        job.copy(status = to, pauseRequested = false, version = job.version + 1)
}
