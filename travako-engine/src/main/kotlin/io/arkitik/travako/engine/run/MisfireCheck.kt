package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.StoreClock
import java.time.Duration

/**
 * A first try is a misfire when it starts later than the threshold after its due time; `JobSpec.misfire` then decides
 * (design section 8). A retry is never a misfire: it is due when its backoff ends, not at the original fire time.
 * Nor is a fire that was already started and cut short (`lastFireAt` equals the due time): it was not late.
 */
internal class MisfireCheck(private val threshold: Duration) {
    fun isMisfire(claim: Claim, time: StoreClock): Boolean =
        claim.job.attempt == 0 && !wasStarted(claim) && Duration.between(due(claim), time.now()) > threshold

    private fun wasStarted(claim: Claim) = claim.job.lastFireAt != null && claim.job.lastFireAt == claim.job.nextFireAt

    /** The moment the store made the job claimable (for a retry that differs from the fire time). */
    private fun due(claim: Claim) = claim.job.nextFireAt ?: claim.scheduledAt

    /** True when the claim is a misfire and the job's policy is [JobSpec.Misfire.Skip]; FireNow runs it anyway. */
    fun mustSkip(claim: Claim, time: StoreClock): Boolean =
        claim.job.spec.misfire == JobSpec.Misfire.Skip && isMisfire(claim, time)
}
