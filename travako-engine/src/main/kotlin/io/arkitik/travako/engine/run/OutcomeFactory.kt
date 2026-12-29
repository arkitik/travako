package io.arkitik.travako.engine.run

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
    misfireThreshold: Duration,
) {
    private val misfire = MisfireCheck(clock, misfireThreshold)
    private val backoff = Backoff()

    /** A null [error] means the run succeeded. */
    fun of(claim: Claim, error: Throwable?): Outcome = when {
        error == null -> Outcome.Succeeded(nextFire(claim))
        claim.job.attempt + 1 < claim.job.spec.maxAttempts -> retry(claim, error)
        else -> Outcome.Failed(nextFire(claim), retry = false, error = describe(error))
    }

    /** Skipped when the claim is a misfire and the job's policy is SKIP; null otherwise. */
    fun skipIfMisfire(claim: Claim): Outcome.Skipped? {
        return if (misfire.mustSkip(claim)) Outcome.Skipped(nextFire(claim)) else null
    }

    private fun retry(claim: Claim, error: Throwable): Outcome {
        val at = backoff.retryAt(claim.job.spec, claim.job.attempt + 1, clock.now())
        return Outcome.Failed(NextFire(at), retry = true, error = describe(error))
    }

    private fun nextFire(claim: Claim): NextFire? =
        calculator.next(claim.job.spec.schedule, claim.scheduledAt, clock.now())?.let { NextFire(it) }

    /** What `lastError` holds: the exception class, and its message when it has one. */
    private fun describe(error: Throwable): String =
        error.message?.let { "${error.javaClass.name}: $it" } ?: error.javaClass.name
}
