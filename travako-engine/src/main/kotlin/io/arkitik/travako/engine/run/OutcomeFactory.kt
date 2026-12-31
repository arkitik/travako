package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.StoreClock
import java.time.Duration

/** Decides how a run ends: next fire, retry with backoff, or misfire skip (design section 8). */
internal class OutcomeFactory(
    private val clock: StoreClock,
    misfireThreshold: Duration,
) {
    private val misfire = MisfireCheck(misfireThreshold)
    private val backoff = Backoff()

    /** The time one run is judged by (see [RunClock]); it throws when the store cannot be read at all. */
    fun startClock(): StoreClock = RunClock(clock)

    /** A null [error] means the run succeeded. */
    fun of(claim: Claim, error: Throwable?, time: StoreClock): Outcome = when {
        error == null -> Outcome.Succeeded(nextFire(claim, time))
        claim.job.attempt + 1 < claim.job.spec.maxAttempts -> retry(claim, error, time)
        else -> Outcome.Failed(nextFire(claim, time), retry = false, error = describe(error))
    }

    fun isMisfire(claim: Claim, time: StoreClock): Boolean = misfire.isMisfire(claim, time)

    /** Skipped when the claim is a misfire and the job's policy is SKIP; null otherwise. */
    fun skipIfMisfire(claim: Claim, time: StoreClock): Outcome.Skipped? {
        return if (misfire.mustSkip(claim, time)) Outcome.Skipped(nextFire(claim, time)) else null
    }

    private fun retry(claim: Claim, error: Throwable, time: StoreClock): Outcome {
        val at = backoff.retryAt(claim.job.spec, claim.job.attempt + 1, time.now())
        return Outcome.Failed(NextFire(at), retry = true, error = describe(error))
    }

    private fun nextFire(claim: Claim, time: StoreClock): NextFire? =
        NextFireCalculator.next(claim.job.spec.schedule, claim.scheduledAt, time.now())?.let { NextFire(it) }

    /** What `lastError` holds: the exception class, and its message when it has one. */
    private fun describe(error: Throwable): String =
        error.message?.let { "${error.javaClass.name}: $it" } ?: error.javaClass.name
}
