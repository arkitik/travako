package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.StoreClock
import java.time.Duration

/** A claim is a misfire when it is later than the threshold; `JobSpec.misfire` then decides (design section 8). */
internal class MisfireCheck(private val clock: StoreClock, private val threshold: Duration) {
    fun isMisfire(claim: Claim): Boolean = Duration.between(claim.scheduledAt, clock.now()) > threshold

    /** True when the claim is a misfire and the job's policy is [JobSpec.Misfire.Skip]; FireNow runs it anyway. */
    fun mustSkip(claim: Claim): Boolean = claim.job.spec.misfire == JobSpec.Misfire.Skip && isMisfire(claim)
}
