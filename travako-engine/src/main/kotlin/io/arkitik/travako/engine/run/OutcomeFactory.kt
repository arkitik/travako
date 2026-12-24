package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.StoreClock
import java.time.Duration

/** Decides how a run ends: next fire, retry with backoff, or misfire skip (design section 8). */
internal class OutcomeFactory(
    private val calculator: NextFireCalculator,
    private val clock: StoreClock,
    private val misfireThreshold: Duration,
) {
    /** A null [error] means the run succeeded. */
    fun of(claim: Claim, error: Throwable?): Outcome = when {
        error == null -> Outcome.Succeeded(nextFire(claim))
        claim.job.attempt + 1 < claim.job.spec.maxAttempts -> retry(claim, error)
        else -> Outcome.Failed(nextFire(claim), retry = false, error = describe(error))
    }

    /** Skipped when the claim is a misfire and the job's policy is SKIP; null otherwise. */
    fun skipIfMisfire(claim: Claim): Outcome.Skipped? {
        val late = Duration.between(claim.scheduledAt, clock.now()) > misfireThreshold
        return if (late && claim.job.spec.misfire == JobSpec.Misfire.Skip) Outcome.Skipped(nextFire(claim)) else null
    }

    private fun retry(claim: Claim, error: Throwable): Outcome {
        val tries = claim.job.attempt + 1
        val at = clock.now().plus(claim.job.spec.backoff.multipliedBy(tries.toLong()))
        return Outcome.Failed(NextFire(at), retry = true, error = describe(error))
    }

    private fun nextFire(claim: Claim): NextFire? =
        calculator.next(claim.job.spec.schedule, claim.scheduledAt, clock.now())?.let { NextFire(it) }

    private fun describe(error: Throwable): String = error.message ?: error.javaClass.name
}
