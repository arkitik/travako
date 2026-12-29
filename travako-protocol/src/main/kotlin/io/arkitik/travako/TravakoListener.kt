package io.arkitik.travako

import java.time.Duration
import java.time.Instant

/**
 * Observes the engine. Every method has a no-op default, so implementers override only what they need.
 * The engine never lets an exception from a listener affect scheduling.
 */
public interface TravakoListener {
    public fun onClaimed(ctx: JobContext) {}

    public fun onStarted(ctx: JobContext) {}

    public fun onSucceeded(ctx: JobContext, took: Duration) {}

    public fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {}

    public fun onSkipped(jobKey: String, scheduledAt: Instant) {}

    /**
     * This node can no longer be sure it owns the job. May be called twice for one run: when that is detected, and
     * when the run is over. Must not block: it can be called on the thread that watches the leases. Do not read
     * `ctx.isCancelled` here: a read counts as the job having seen it, which changes how the run is stored.
     */
    public fun onLeaseLost(ctx: JobContext) {}

    public fun onHandlerMissing(jobKey: String, handler: String) {}

    public fun onStoreError(operation: String, error: Throwable) {}
}
