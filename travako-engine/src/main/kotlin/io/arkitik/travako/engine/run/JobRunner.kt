package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.Outcome

/** Runs one claim on a worker thread: resolve the handler, check misfire, run, complete with the outcome. */
internal class JobRunner(
    private val claims: ClaimStore,
    private val resolver: JobResolver,
    private val outcomes: OutcomeFactory,
    private val executor: RunExecutor,
) {
    // Suppressed on purpose: a store failure while deciding the outcome must not escape the worker thread; the job
    // then stays RUNNING until its lease expires and another node takes it over.
    @Suppress("TooGenericExceptionCaught")
    fun run(claim: Claim) {
        try {
            runClaim(claim)
        } catch (e: Exception) {
            executor.storeError("run", e)
        }
    }

    private fun runClaim(claim: Claim) {
        val job = resolver.resolve(claim.job.spec.handler)
        if (job == null) {
            resolver.markMissing(claim.job.spec.handler)
            executor.missing(claim)
            complete(claim, Outcome.Released)
            return
        }
        val skipped = outcomes.skipIfMisfire(claim)
        if (skipped != null) {
            executor.skipped(claim)
            complete(claim, skipped)
            return
        }
        val result = executor.run(job, claim)
        val outcome = outcomeOf(claim, result)
        executor.report(result, outcome is Outcome.Failed && outcome.retry)
        if (!complete(claim, outcome)) executor.leaseLost(result)
    }

    /**
     * A run cut short by shutdown is handed back (Released) so another node runs it, not counted as a failure.
     * A run cut short by its own timeout (`JobSpec.timeout`) is a failure and goes through retry like any other.
     */
    private fun outcomeOf(claim: Claim, result: RunResult): Outcome =
        if (result.error != null && result.ctx.isCancelled && !result.ctx.isTimedOut) {
            Outcome.Released
        } else {
            outcomes.of(claim, result.error)
        }

    // Suppressed on purpose: a store may fail with any exception; the run is then left to lease expiry.
    @Suppress("TooGenericExceptionCaught")
    private fun complete(claim: Claim, outcome: Outcome): Boolean = try {
        claims.complete(claim, outcome)
    } catch (e: Exception) {
        executor.storeError("complete", e)
        true
    }
}
