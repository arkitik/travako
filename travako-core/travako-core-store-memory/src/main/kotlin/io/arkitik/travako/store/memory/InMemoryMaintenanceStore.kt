package io.arkitik.travako.store.memory

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.PurgeResult
import java.time.Instant

internal class InMemoryMaintenanceStore(private val state: InMemoryState) : MaintenanceStore {
    override fun reclaimExpired(cluster: String): Int = state.atomically {
        val now = state.now()
        val expired = state.jobs.values.filter {
            it.cluster == cluster && it.status == JobStatus.RUNNING && it.leaseUntil?.isBefore(now) == true
        }
        expired.forEach { state.jobs[cluster to it.spec.key] = it.released(now) }
        expired.size
    }

    override fun purge(
        cluster: String,
        doneBefore: Instant,
        runnersBefore: Instant,
        keepJobs: Set<String>,
    ): PurgeResult = state.atomically {
        val jobs = state.jobs.values.filter {
            it.cluster == cluster && it.status in FINISHED && it.updatedAt.isBefore(doneBefore) &&
                    it.spec.key !in keepJobs
        }
        val runners = state.runners.values.filter {
            it.info.cluster == cluster && !it.up && it.lastHeartbeat.isBefore(runnersBefore)
        }
        jobs.forEach { state.jobs.remove(cluster to it.spec.key) }
        runners.forEach { state.runners.remove(cluster to it.info.runnerId) }
        PurgeResult(jobs.size, runners.size)
    }

    private companion object {
        val FINISHED = setOf(JobStatus.DONE, JobStatus.FAILED)
    }
}
