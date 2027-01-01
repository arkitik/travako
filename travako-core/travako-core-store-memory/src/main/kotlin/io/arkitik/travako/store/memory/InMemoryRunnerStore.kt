package io.arkitik.travako.store.memory

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.RunningRow
import java.time.Instant

internal class InMemoryRunnerStore(private val state: InMemoryState) : RunnerStore {
    override fun registerRunner(runner: RunnerInfo) {
        state.atomically {
            rejectDuplicate(runner)
            val known = state.runners.put(runner.cluster to runner.runnerId, RunnerRow(runner, true, state.now()))
            if (known != null) state.releaseJobsOf(runner.cluster, runner.runnerId)
        }
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): Boolean =
        state.atomically {
            val row = state.runners[cluster to runnerId] ?: return@atomically false
            state.runners[cluster to runnerId] = row.copy(up = true, lastHeartbeat = state.now())
            heldBy(cluster, runnerId).forEach { state.jobs[cluster to it.spec.key] = it.copy(leaseUntil = leaseUntil) }
            true
        }

    override fun runningOf(cluster: String, runnerId: String): List<RunningRow> = state.atomically {
        heldBy(cluster, runnerId).map { RunningRow(it.spec.key, it.version, it.createdAt) }
    }

    override fun deregisterRunner(cluster: String, runnerId: String): Int = state.atomically {
        state.runners[cluster to runnerId]?.let { state.runners[cluster to runnerId] = it.copy(up = false) }
        state.releaseJobsOf(cluster, runnerId)
    }

    private fun heldBy(cluster: String, runnerId: String) = state.jobs.values.filter {
        it.cluster == cluster && it.owner == runnerId && it.status == JobStatus.RUNNING
    }

    private fun rejectDuplicate(runner: RunnerInfo) {
        val existing = state.runners[runner.cluster to runner.runnerId] ?: return
        val live = existing.up && existing.lastHeartbeat.plus(runner.aliveWithin).isAfter(state.now())
        if (live && existing.info.host != runner.host) {
            throw DuplicateRunnerId("runner id ${runner.runnerId} is in use by host ${existing.info.host}")
        }
    }
}
