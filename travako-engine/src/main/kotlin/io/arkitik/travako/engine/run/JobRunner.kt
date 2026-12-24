package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.Outcome

/** Runs one claim on a worker thread: resolve the handler, check misfire, run, complete with the outcome. */
internal class JobRunner(
    private val completions: Completions,
    private val resolver: JobResolver,
    private val outcomes: OutcomeFactory,
    private val executor: RunExecutor,
) {
    // Suppressed on purpose: whatever goes wrong around a run (a throwing JobFactory, a failing outcome calculation,
    // an Error from a listener) must still end in a stored outcome, or the row would stay RUNNING and keep its lease
    // for good. A virtual machine error is rethrown once the outcome is stored.
    @Suppress("TooGenericExceptionCaught")
    fun run(claim: Claim) {
        try {
            runClaim(claim)
        } catch (e: VirtualMachineError) {
            fail(claim, e)
            throw e
        } catch (e: Throwable) {
            fail(claim, e)
        }
    }

    private fun fail(claim: Claim, error: Throwable) {
        completions.complete(claim, fallbackOutcome(claim, error))
        executor.storeError("run", error)
    }

    // Suppressed on purpose: if even the failure outcome cannot be computed, hand the claim back unchanged.
    @Suppress("TooGenericExceptionCaught")
    private fun fallbackOutcome(claim: Claim, error: Throwable): Outcome = try {
        outcomes.of(claim, error)
    } catch (_: Throwable) {
        Outcome.Released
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
        if (outcome !is Outcome.Released) executor.report(result, outcome is Outcome.Failed && outcome.retry)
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

    private fun complete(claim: Claim, outcome: Outcome): Boolean = completions.complete(claim, outcome)
}
