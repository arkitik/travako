package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.Claim
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.TimeoutException

/** The outcome of calling a handler: its context, the error if it threw, and how long it took. */
internal data class RunResult(val ctx: RunContext, val error: Throwable?, val took: Duration)

/** Calls handlers and reports what happens to the listeners and the log. */
internal class RunExecutor(
    private val running: RunningJobs,
    private val events: ListenerDispatcher,
    private val runnerId: String,
    private val watch: TimeoutWatch,
) {
    private val log = LoggerFactory.getLogger(RunExecutor::class.java)

    // Suppressed on purpose: a job is foreign code and may throw anything; every throwable means "the run failed".
    @Suppress("TooGenericExceptionCaught")
    fun run(job: Job, claim: Claim): RunResult {
        val ctx = RunContext(claim, runnerId)
        running.add(ctx)
        ctx.bind(Thread.currentThread())
        val started = System.nanoTime()
        val guard = watch.watch(ctx)
        var error: Throwable? = null
        try {
            events.onClaimed(ctx)
            events.onStarted(ctx)
            job.run(ctx)
        } catch (e: Throwable) {
            error = e
        }
        val timedOut = end(ctx, guard)
        return RunResult(ctx, if (timedOut) timeoutError(ctx) else error, Duration.ofNanos(System.nanoTime() - started))
    }

    /** Stops the timeout watch and unbinds the thread; a late interrupt is cleared so it cannot reach the next job. */
    private fun end(ctx: RunContext, guard: TimeoutWatch.Guard): Boolean {
        val timedOut = guard.close()
        ctx.bind(null)
        Thread.interrupted()
        running.remove(ctx)
        return timedOut
    }

    private fun timeoutError(ctx: RunContext) = TimeoutException("job ${ctx.jobKey} timed out after ${ctx.timeout}")

    fun report(result: RunResult, willRetry: Boolean) {
        val error = result.error
        if (error == null) {
            events.onSucceeded(result.ctx, result.took)
        } else {
            events.onFailed(result.ctx, error, willRetry)
        }
    }

    fun skipped(claim: Claim) {
        events.onSkipped(claim.job.spec.key, claim.scheduledAt)
    }

    fun missing(claim: Claim) {
        log.warn("No handler {} on this node for job {}; claim released", claim.job.spec.handler, claim.job.spec.key)
        events.onHandlerMissing(claim.job.spec.key, claim.job.spec.handler)
    }

    fun leaseLost(result: RunResult) {
        result.ctx.cancel()
        log.warn("Job {} was removed or its lease lost during the run; result dropped", result.ctx.jobKey)
        events.onLeaseLost(result.ctx)
    }

    fun storeError(operation: String, error: Throwable) {
        events.onStoreError(operation, error)
    }
}
