package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.Claim
import org.slf4j.LoggerFactory
import org.slf4j.MDC
import java.time.Duration
import java.util.concurrent.TimeoutException

/** The outcome of calling a handler: its context, the error if it threw, and how long it took. */
internal data class RunResult(val ctx: RunContext, val error: Throwable?, val took: Duration)

/**
 * Names the job on the thread and in the log context while [block] runs, so that the job's own log lines and a thread
 * dump say which job it is. Both are put back afterwards.
 */
private inline fun <T> labelled(ctx: RunContext, block: () -> T): T {
    val thread = Thread.currentThread()
    val name = thread.name
    thread.name = "$name [${ctx.jobKey}]"
    MDC.put("travako.job", ctx.jobKey)
    MDC.put("travako.runner", ctx.runnerId)
    MDC.put("travako.fence", ctx.fence.toString())
    try {
        return block()
    } finally {
        listOf("travako.job", "travako.runner", "travako.fence").forEach(MDC::remove)
        thread.name = name
    }
}

/** Calls handlers and reports what happens to the listeners and the log. */
internal class RunExecutor(
    private val running: RunningJobs,
    private val events: ListenerDispatcher,
    private val runnerId: String,
    private val watch: TimeoutWatch,
) {
    private val log = LoggerFactory.getLogger(RunExecutor::class.java)

    /** [leasedAt] is the `System.nanoTime` taken before the claim was requested. */
    fun run(job: Job, claim: Claim, leasedAt: Long, misfired: Boolean): RunResult {
        val ctx = RunContext(claim, runnerId, leasedAt)
        running.add(ctx)
        ctx.bind(Thread.currentThread())
        val started = System.nanoTime()
        val guard = watch.watch(ctx)
        val error = call(job, ctx, misfired)
        val timedOut = end(ctx, guard)
        return RunResult(ctx, if (timedOut) timeoutError(ctx) else error, Duration.ofNanos(System.nanoTime() - started))
    }

    /** Runs the handler; what it threw, or null. */
    // Suppressed on purpose: a job is foreign code and may throw anything; every throwable means "the run failed".
    @Suppress("TooGenericExceptionCaught")
    private fun call(job: Job, ctx: RunContext, misfired: Boolean): Throwable? = labelled(ctx) {
        try {
            events.onClaimed(ctx)
            events.onStarted(ctx)
            if (misfired) events.onMisfire(ctx.jobKey, ctx.scheduledAt)
            job.run(ctx)
            null
        } catch (e: Throwable) {
            e
        }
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
        log.warn("Job {} was removed or its lease lost during the run; result not recorded", result.ctx.jobKey)
        events.onLeaseLost(result.ctx)
    }

    /** A lost lease is reported here too: listeners learn that the run is over. */
    fun handedBack(result: RunResult) {
        log.info("Job {} was cut short; handing it back to run again", result.ctx.jobKey)
        if (result.ctx.isLeaseLost) events.onLeaseLost(result.ctx)
    }

    fun storeError(operation: String, error: Throwable) {
        events.onStoreError(operation, error)
    }
}
