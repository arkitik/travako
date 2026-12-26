package io.arkitik.travako.store.memory

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import java.time.Instant

internal class InMemoryRunnerStore(private val state: InMemoryState) : RunnerStore {
    override fun registerRunner(runner: RunnerInfo) {
        state.atomically {
            rejectDuplicate(runner)
            state.releaseJobsOf(runner.cluster, runner.runnerId)
            state.runners[runner.cluster to runner.runnerId] = RunnerRow(runner, true, state.now())
        }
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult =
        state.atomically {
            val row = state.runners[cluster to runnerId] ?: return@atomically HeartbeatResult(0, false)
            state.runners[cluster to runnerId] = row.copy(up = true, lastHeartbeat = state.now())
            val running = state.jobs.values.filter {
                it.cluster == cluster && it.owner == runnerId && it.status == JobStatus.RUNNING
            }
            running.forEach { state.jobs[cluster to it.spec.key] = it.copy(leaseUntil = leaseUntil) }
            HeartbeatResult(running.size, true)
        }

    override fun deregisterRunner(cluster: String, runnerId: String): Int = state.atomically {
        state.runners[cluster to runnerId]?.let { state.runners[cluster to runnerId] = it.copy(up = false) }
        state.releaseJobsOf(cluster, runnerId)
    }

    private fun rejectDuplicate(runner: RunnerInfo) {
        val existing = state.runners[runner.cluster to runner.runnerId] ?: return
        val live = existing.up && existing.lastHeartbeat.plus(runner.aliveWithin).isAfter(state.now())
        if (live && existing.info.host != runner.host) {
            throw DuplicateRunnerId("runner id ${runner.runnerId} is in use by host ${existing.info.host}")
        }
    }
}
