package io.arkitik.travako.store.memory

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.UpsertResult

internal class InMemoryJobStore(private val state: InMemoryState) : JobStore {
    override fun upsertJob(job: NewJob): UpsertResult = state.atomically {
        val id = job.cluster to job.spec.key
        val existing = state.jobs[id]
        when {
            existing == null && job.onConflict == OnConflict.UPDATE_SPEC -> UpsertResult(created(job), false)
            existing == null -> UpsertResult(state.jobs.getOrPut(id) { created(job) }, true)
            job.onConflict == OnConflict.KEEP -> UpsertResult(existing, false)
            else -> UpsertResult(updated(existing, job).also { state.jobs[id] = it }, false)
        }
    }

    override fun deleteJob(cluster: String, key: String): Boolean =
        state.atomically { state.jobs.remove(cluster to key) != null }

    override fun find(cluster: String, key: String): JobRecord? = state.atomically { state.jobs[cluster to key] }

    override fun list(cluster: String, filter: JobFilter): List<JobRecord> = state.atomically {
        state.jobs.values
            .filter { it.cluster == cluster }
            .filter { filter.status.isEmpty() || it.status in filter.status }
            .filter { filter.handler == null || it.spec.handler == filter.handler }
            .sortedBy { it.spec.key }
            .take(filter.limit)
    }

    override fun setPaused(cluster: String, key: String, paused: Boolean): Boolean = state.atomically {
        val job = state.jobs[cluster to key] ?: return@atomically false
        val changed = pausedState(job, paused) ?: return@atomically false
        state.jobs[cluster to key] = changed.copy(updatedAt = state.now())
        job.status != JobStatus.RUNNING || job.pauseRequested != paused
    }

    /** WAITING and PAUSED switch directly; a RUNNING job records the request, which `complete` applies. */
    private fun pausedState(job: JobRecord, paused: Boolean): JobRecord? = when {
        job.status == JobStatus.RUNNING -> job.copy(pauseRequested = paused)
        paused && job.status == JobStatus.WAITING -> job.copy(status = JobStatus.PAUSED)
        !paused && job.status == JobStatus.PAUSED -> job.copy(status = JobStatus.WAITING)
        else -> null
    }

    override fun triggerNow(cluster: String, key: String): Boolean = state.atomically {
        val job = state.jobs[cluster to key]
        if (job == null || job.status != JobStatus.WAITING) return@atomically false
        state.jobs[cluster to key] = job.copy(nextFireAt = state.now(), updatedAt = state.now())
        true
    }

    private fun created(job: NewJob): JobRecord = JobRecord(
        cluster = job.cluster, spec = job.spec, status = JobStatus.WAITING, pauseRequested = false,
        nextFireAt = job.nextFireAt, lastFireAt = null, owner = null, leaseUntil = null, version = 0,
        attempt = 0, lastError = null, createdAt = state.now(), updatedAt = state.now(),
    )

    /**
     * A RUNNING row keeps its state (rule 10) except that a changed schedule sets its next fire (rule 15); any row
     * keeps it for `UPDATE_SPEC`; other rows take the new fire time and become schedulable again.
     */
    private fun updated(existing: JobRecord, job: NewJob): JobRecord {
        val spec = if (job.keepParams) job.spec.copy(params = existing.spec.params) else job.spec
        val withSpec = existing.copy(spec = spec, updatedAt = state.now())
        if (job.onConflict == OnConflict.UPDATE_SPEC) return withSpec
        if (existing.status == JobStatus.RUNNING) {
            // A changed schedule leaves its first fire on the running row, which `complete` then keeps.
            val rescheduled = existing.spec.schedule != job.spec.schedule
            return if (rescheduled) withSpec.copy(nextFireAt = job.nextFireAt, attempt = 0) else withSpec
        }
        val status = if (existing.status == JobStatus.PAUSED) JobStatus.PAUSED else JobStatus.WAITING
        // Moving a job onto the time of its last fire is a new fire, not an interrupted one.
        val moved = existing.nextFireAt != job.nextFireAt
        val lastFireAt = existing.lastFireAt.takeUnless { moved && it == job.nextFireAt }
        return withSpec.copy(status = status, nextFireAt = job.nextFireAt, lastFireAt = lastFireAt, attempt = 0)
    }
}
