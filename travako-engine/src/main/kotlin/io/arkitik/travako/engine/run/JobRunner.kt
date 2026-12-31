package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.StoreClock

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
    fun run(claim: Claim, leasedAt: Long = System.nanoTime()) {
        var time: StoreClock? = null
        try {
            val started = outcomes.startClock()
            time = started
            runClaim(claim, started, leasedAt)
        } catch (e: VirtualMachineError) {
            fail(claim, time, e)
            throw e
        } catch (e: Throwable) {
            fail(claim, time, e)
        }
    }

    private fun fail(claim: Claim, time: StoreClock?, error: Throwable) {
        completions.complete(claim, fallbackOutcome(claim, time, error))
        executor.storeError("run", error)
    }

    // Suppressed on purpose: if even the failure outcome cannot be computed, hand the claim back unchanged. Without a
    // clock the store could not be read before the run, so nothing ran and the claim is handed back too.
    @Suppress("TooGenericExceptionCaught")
    private fun fallbackOutcome(claim: Claim, time: StoreClock?, error: Throwable): Outcome = try {
        if (time == null) Outcome.Released else outcomes.of(claim, error, time)
    } catch (_: Throwable) {
        Outcome.Released
    }

    private fun runClaim(claim: Claim, time: StoreClock, leasedAt: Long) {
        val job = resolver.resolve(claim.job.spec.handler)
        if (job == null) {
            resolver.markMissing(claim.job.spec.handler)
            executor.missing(claim)
            complete(claim, Outcome.Released)
            return
        }
        val skipped = outcomes.skipIfMisfire(claim, time)
        if (skipped != null) {
            executor.skipped(claim)
            complete(claim, skipped)
            return
        }
        // A misfire that gets here runs anyway (FireNow).
        finish(claim, time, executor.run(job, claim, leasedAt, outcomes.isMisfire(claim, time)))
    }

    private fun finish(claim: Claim, time: StoreClock, result: RunResult) {
        val outcome = outcomeOf(claim, time, result)
        val interrupted = outcome is Outcome.Interrupted
        if (!interrupted) executor.report(result, outcome is Outcome.Failed && outcome.retry)
        if (!complete(claim, outcome)) {
            executor.leaseLost(result)
        } else if (interrupted) {
            executor.handedBack(result)
        }
    }

    /**
     * A run cut short by shutdown or a lost lease is handed back (Interrupted) so that it runs again, not counted as a
     * failure or a success. A run cut short by its own timeout (`JobSpec.timeout`) goes through retry like any other.
     */
    private fun outcomeOf(claim: Claim, time: StoreClock, result: RunResult): Outcome =
        if (result.ctx.wasCutShort()) Outcome.Interrupted else outcomes.of(claim, result.error, time)

    private fun complete(claim: Claim, outcome: Outcome): Boolean = completions.complete(claim, outcome)
}
