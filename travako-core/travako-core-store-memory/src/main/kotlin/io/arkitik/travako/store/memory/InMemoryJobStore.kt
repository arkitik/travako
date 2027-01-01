package io.arkitik.travako.store.memory

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.UpsertResult
import java.time.Instant

internal class InMemoryJobStore(private val state: InMemoryState) : JobStore {
    override fun upsertJob(job: NewJob): UpsertResult = state.atomically {
        val id = job.cluster to job.spec.key
        val existing = state.jobs[id]
        when {
            existing == null && job.onConflict == OnConflict.UPDATE_SPEC ->
                UpsertResult(JobChange.created(job, state.now()), false)
            existing == null -> UpsertResult(state.jobs.getOrPut(id) { JobChange.created(job, state.now()) }, true)
            job.onConflict == OnConflict.KEEP -> UpsertResult(existing, false)
            else -> UpsertResult(JobChange.updated(existing, job, state.now()).also { state.jobs[id] = it }, false)
        }
    }

    override fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean =
        change(cluster, key) { JobChange.rescheduled(it, schedule, nextFireAt, state.now()) }

    override fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean =
        change(cluster, key) { it.copy(spec = it.spec.copy(params = params), updatedAt = state.now()) }

    private fun change(cluster: String, key: String, to: (JobRecord) -> JobRecord): Boolean = state.atomically {
        state.jobs.computeIfPresent(cluster to key) { _, job -> to(job) } != null
    }

    override fun deleteJob(cluster: String, key: String): Boolean =
        state.atomically { state.jobs.remove(cluster to key) != null }

    override fun find(cluster: String, key: String): JobRecord? = state.atomically { state.jobs[cluster to key] }

    override fun list(cluster: String, filter: JobFilter): List<JobRecord> = state.atomically {
        state.jobs.values
            .filter { it.cluster == cluster }
            .filter { filter.status.isEmpty() || it.status in filter.status }
            .filter { filter.handler == null || it.spec.handler == filter.handler }
            .filter { filter.dueBefore == null || it.nextFireAt?.isBefore(filter.dueBefore) == true }
            .filter { it.spec.handler !in filter.excludeHandlers }
            .sortedBy { it.spec.key }
            .take(filter.limit)
    }

    override fun setPaused(cluster: String, key: String, paused: Boolean): Boolean = state.atomically {
        val job = state.jobs[cluster to key] ?: return@atomically false
        val changed = JobChange.pausedState(job, paused) ?: return@atomically false
        state.jobs[cluster to key] = changed.copy(updatedAt = state.now())
        job.status != JobStatus.RUNNING || job.pauseRequested != paused
    }

    override fun triggerNow(cluster: String, key: String): Boolean = state.atomically {
        val job = state.jobs[cluster to key]
        if (job == null || job.status != JobStatus.WAITING) return@atomically false
        state.jobs[cluster to key] = job.copy(nextFireAt = state.now(), updatedAt = state.now())
        true
    }
}
