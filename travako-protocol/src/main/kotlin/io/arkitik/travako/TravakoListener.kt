package io.arkitik.travako

import java.time.Duration
import java.time.Instant

/**
 * Observes the engine. Every method has a no-op default, so implementers override only what they need.
 * The engine never lets an exception from a listener affect scheduling.
 */
interface TravakoListener {
    fun onClaimed(ctx: JobContext) {}

    fun onStarted(ctx: JobContext) {}

    fun onSucceeded(ctx: JobContext, took: Duration) {}

    fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {}

    fun onSkipped(jobKey: String, scheduledAt: Instant) {}

    /**
     * A run that starts later than the misfire threshold after its fire was due, under `Misfire.FireNow`; with
     * `Misfire.Skip` the fire is not run and [onSkipped] is called. Running a fire again after it was cut short is
     * not a misfire.
     */
    fun onMisfire(jobKey: String, scheduledAt: Instant) {}

    /**
     * This node can no longer be sure it owns the job. May be called twice for one run: when that is detected, and
     * when the run is over. Must not block: it can be called on the thread that watches the leases. Do not read
     * `ctx.isCancelled` here: a read counts as the job having seen it, which changes how the run is stored.
     */
    fun onLeaseLost(ctx: JobContext) {}

    fun onHandlerMissing(jobKey: String, handler: String) {}

    fun onStoreError(operation: String, error: Throwable) {}
}
