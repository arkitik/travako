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
    fun run(claim: Claim) {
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
        val outcome = outcomes.of(claim, result.error)
        executor.report(result, outcome is Outcome.Failed && outcome.retry)
        if (!complete(claim, outcome)) executor.leaseLost(result)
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
