package io.arkitik.travako.spring

import io.arkitik.travako.JobContext
import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.micrometer.core.instrument.Gauge
import io.micrometer.core.instrument.MeterRegistry
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.SmartInitializingSingleton
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * The Micrometer metrics (contracts/starter-api.md), built from the engine's listener events alone: the starter holds
 * no scheduling logic. It binds to the application's `MeterRegistry` once all singletons exist, so the order of
 * auto-configuration does not matter; with no registry it does nothing. `travako.jobs.misfires` counts first tries that
 * start later than `misfire-threshold` after their fire time, by this node's clock.
 */
internal class TravakoMetrics(
    private val registry: ObjectProvider<MeterRegistry>,
    facade: ObjectProvider<Travako>,
    private val misfireThreshold: Duration,
    private val clock: Clock = Clock.systemUTC(),
) : TravakoListener, SmartInitializingSingleton {
    @Volatile private var meters: MeterRegistry? = null
    private val started = ConcurrentHashMap<String, Long>()
    private val active = AtomicInteger()
    private val orphans = OrphanCount(facade, clock)

    override fun afterSingletonsInstantiated() {
        val bound = registry.getIfUnique() ?: return
        Gauge.builder("travako.workers.active", active) { it.get().toDouble() }.register(bound)
        Gauge.builder("travako.jobs.orphaned", orphans) { it.count().toDouble() }.register(bound)
        meters = bound
    }

    override fun onStarted(ctx: JobContext) {
        started[runId(ctx)] = System.nanoTime()
        active.incrementAndGet()
        val late = Duration.between(ctx.scheduledAt, clock.instant()) > misfireThreshold
        if (ctx.attempt == 1 && late) meters?.counter("travako.jobs.misfires")?.increment()
    }

    override fun onSucceeded(ctx: JobContext, took: Duration) = finish(ctx, "success", took)

    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {
        val began = started[runId(ctx)]
        val took = if (began == null) Duration.ZERO else Duration.ofNanos(System.nanoTime() - began)
        finish(ctx, if (willRetry) "retry" else "failure", took)
    }

    override fun onSkipped(jobKey: String, scheduledAt: Instant) {
        meters?.counter("travako.jobs.skipped", "job", jobKey)?.increment()
    }

    override fun onLeaseLost(ctx: JobContext) {
        meters?.counter("travako.jobs.lease.lost")?.increment()
    }

    override fun onHandlerMissing(jobKey: String, handler: String) {
        meters?.counter("travako.jobs.handler.missing")?.increment()
    }

    override fun onStoreError(operation: String, error: Throwable) {
        meters?.counter("travako.store.errors", "operation", operation)?.increment()
    }

    private fun finish(ctx: JobContext, outcome: String, took: Duration) {
        started.remove(runId(ctx))
        active.decrementAndGet()
        meters?.timer("travako.jobs.executions", "job", ctx.jobKey, "handler", ctx.handler, "outcome", outcome)
            ?.record(took)
    }

    private fun runId(ctx: JobContext) = "${ctx.jobKey}#${ctx.fence}"
}
