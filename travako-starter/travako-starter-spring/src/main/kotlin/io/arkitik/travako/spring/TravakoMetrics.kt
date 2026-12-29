package io.arkitik.travako.spring

import io.arkitik.travako.JobContext
import io.arkitik.travako.TravakoListener
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import java.time.Clock
import java.time.Duration
import java.time.Instant

/**
 * The Micrometer metrics (contracts/starter-api.md), built from the engine's listener events alone: the starter holds
 * no scheduling logic. It binds to the application's `MeterRegistry` once all singletons exist, so the order of
 * auto-configuration does not matter; with no registry it does nothing. `travako.jobs.misfires` counts first tries that
 * start later than `misfire-threshold` after their fire time, by this node's clock. No meter is tagged with the job
 * key: keys are unbounded, and every tag value is a new meter that the registry never releases.
 */
internal class TravakoMetrics(
    private val registry: ObjectProvider<MeterRegistry>,
    private val orphans: OrphanCount,
    private val misfireThreshold: Duration,
    private val clock: Clock = Clock.systemUTC(),
) : TravakoListener, SmartInitializingSingleton {
    @Volatile private var meters: MeterRegistry? = null
    private val runs = RunLedger()

    override fun afterSingletonsInstantiated() {
        val bound = registry.getIfUnique() ?: return
        Gauge.builder("travako.workers.active", runs) { it.active().toDouble() }.register(bound)
        Gauge.builder("travako.jobs.orphaned", orphans) { it.count().toDouble() }.register(bound)
        meters = bound
    }

    override fun onStarted(ctx: JobContext) {
        runs.begin(ctx)
        val late = Duration.between(ctx.scheduledAt, clock.instant()) > misfireThreshold
        if (ctx.attempt == 1 && late) meters?.counter("travako.jobs.misfires")?.increment()
    }

    override fun onSucceeded(ctx: JobContext, took: Duration) = finish(ctx, "success", took)

    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {
        finish(ctx, if (willRetry) "retry" else "failure", runs.took(ctx))
    }

    override fun onSkipped(jobKey: String, scheduledAt: Instant) {
        meters?.counter("travako.jobs.skipped")?.increment()
    }

    // The heartbeat reports a lost lease at every beat while the run goes on, and the worker reports it once more when
    // the run is over and its completion is refused. It counts once per run. Only the worker's report ends the run: a
    // job that ignores the cancel still holds its worker until then, and the heartbeat's report leaves it active.
    override fun onLeaseLost(ctx: JobContext) {
        if (runs.firstLoss(ctx)) meters?.counter("travako.jobs.lease.lost")?.increment()
        if (runs.reportedByWorker(ctx)) runs.end(ctx)
    }

    override fun onHandlerMissing(jobKey: String, handler: String) {
        meters?.counter("travako.jobs.handler.missing")?.increment()
    }

    override fun onStoreError(operation: String, error: Throwable) {
        meters?.counter("travako.store.errors", "operation", operation)?.increment()
    }

    private fun finish(ctx: JobContext, outcome: String, took: Duration) {
        runs.end(ctx)
        meters?.timer("travako.jobs.executions", "handler", ctx.handler, "outcome", outcome)
            ?.record(took)
    }
}
