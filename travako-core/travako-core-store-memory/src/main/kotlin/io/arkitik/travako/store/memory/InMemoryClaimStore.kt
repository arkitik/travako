package io.arkitik.travako.store.memory

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.CompletedJob
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.Outcome
import java.time.Instant

internal class InMemoryClaimStore(private val state: InMemoryState) : ClaimStore {
    override fun claimDue(request: ClaimRequest): ClaimResult = state.atomically {
        val now = state.now()
        val candidates = state.jobs.values.filter { claimable(it, request) }
            .mapNotNull { job -> job.nextFireAt?.let { job to it } }
            .sortedBy { it.second }
        val (due, later) = candidates.partition { !it.second.isAfter(now) }
        val claims = due.take(maxOf(request.limit, 0)).map { claim(it.first, request, now) }
        ClaimResult(claims, later.firstOrNull()?.second)
    }

    override fun complete(claim: Claim, outcome: Outcome): Boolean = state.atomically {
        val id = claim.job.cluster to claim.job.spec.key
        val current = state.jobs[id]
        if (current == null || !ownsClaim(current, claim)) return@atomically false
        state.jobs[id] = CompletedJob.apply(current, claim, outcome, state.now())
        true
    }

    /** `createdAt` tells a job deleted and created again under the same key from the one that was claimed. */
    private fun ownsClaim(job: JobRecord, claim: Claim): Boolean =
        job.status == JobStatus.RUNNING && job.owner == claim.job.owner && job.version == claim.fence &&
                job.createdAt == claim.job.createdAt

    private fun claimable(job: JobRecord, request: ClaimRequest): Boolean =
        job.cluster == request.cluster && job.status == JobStatus.WAITING && job.nextFireAt != null &&
                job.spec.handler !in request.excludeHandlers &&
            (job.spec.handler in request.handlers || request.handlerPrefixes.any { job.spec.handler.startsWith(it) })

    /** The fire time of a retry is the one of its first try (`lastFireAt`), not the backed-off due time. */
    private fun fireTime(job: JobRecord): Instant =
        if (job.attempt > 0) job.lastFireAt ?: checkNotNull(job.nextFireAt) else checkNotNull(job.nextFireAt)

    private fun claim(job: JobRecord, request: ClaimRequest, now: Instant): Claim {
        val running = job.copy(
            status = JobStatus.RUNNING,
            pauseRequested = false,
            owner = request.runnerId,
            leaseUntil = now.plus(request.leaseDuration),
            version = job.version + 1,
            updatedAt = now,
        )
        state.jobs[job.cluster to job.spec.key] = running
        return Claim(running, fireTime(job), running.version)
    }
}
