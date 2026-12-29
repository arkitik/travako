package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.jobSpec
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.store.memory.InMemoryStore
import io.arkitik.travako.store.tck.MutableClock
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** FR-010: every metric of the contract comes from the matching listener event. */
internal class TravakoMetricsTest {
    private val registry = SimpleMeterRegistry()
    private val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
    private val travako: Travako = TravakoEngine.builder().cluster("c").store(InMemoryStore(clock)).build()
    private val threshold = Duration.ofSeconds(30)

    private fun metrics(withRegistry: Boolean = true): TravakoMetrics {
        val registries = DefaultListableBeanFactory().apply { if (withRegistry) registerSingleton("r", registry) }
        val facades = DefaultListableBeanFactory().apply { registerSingleton("t", travako) }
        return TravakoMetrics(
            registries.getBeanProvider(MeterRegistry::class.java),
            OrphanCount(facades.getBeanProvider(Travako::class.java), clock),
            threshold,
            clock,
        ).also { it.afterSingletonsInstantiated() }
    }

    private fun timer(outcome: String) =
        registry.find("travako.jobs.executions").tags("handler", "h", "outcome", outcome).timer()

    @Test
    fun `a success is a timed execution with the outcome success and the active gauge goes up and back`() {
        val metrics = metrics()
        val ctx = FakeContext(scheduledAt = clock.instant())
        metrics.onStarted(ctx)
        assertEquals(1.0, registry.get("travako.workers.active").gauge().value())
        metrics.onSucceeded(ctx, Duration.ofSeconds(2))
        assertEquals(0.0, registry.get("travako.workers.active").gauge().value())
        assertEquals(1, timer("success")!!.count())
        assertEquals(2.0, timer("success")!!.totalTime(TimeUnit.SECONDS))
    }

    @Test
    fun `a failure is outcome retry when the engine will retry and failure when it will not`() {
        val metrics = metrics()
        val first = FakeContext(fence = 1)
        val second = FakeContext(fence = 2)
        metrics.onStarted(first)
        metrics.onFailed(first, IllegalStateException("x"), willRetry = true)
        metrics.onStarted(second)
        metrics.onFailed(second, IllegalStateException("x"), willRetry = false)
        assertEquals(1, timer("retry")!!.count())
        assertEquals(1, timer("failure")!!.count())
        assertEquals(0.0, registry.get("travako.workers.active").gauge().value())
    }

    @Test
    fun `a first try that starts later than the threshold is a misfire and a retry or a timely start is not`() {
        val metrics = metrics()
        val late = clock.instant().minusSeconds(31)
        metrics.onStarted(FakeContext(scheduledAt = clock.instant().minusSeconds(29), fence = 1))
        metrics.onStarted(FakeContext(scheduledAt = late, attempt = 2, fence = 2))
        assertNull(registry.find("travako.jobs.misfires").counter()?.takeIf { it.count() > 0 })
        metrics.onStarted(FakeContext(scheduledAt = late, attempt = 1, fence = 3))
        assertEquals(1.0, registry.get("travako.jobs.misfires").counter().count())
    }

    @Test
    fun `job keys add no meters`() {
        val metrics = metrics()
        repeat(3) { n ->
            val ctx = FakeContext(jobKey = "order-$n", fence = n.toLong())
            metrics.onStarted(ctx)
            metrics.onSucceeded(ctx, Duration.ofSeconds(1))
            metrics.onSkipped("order-$n", clock.instant())
        }
        assertEquals(1, registry.find("travako.jobs.executions").timers().size)
        assertEquals(1, registry.find("travako.jobs.skipped").counters().size)
        assertTrue(registry.meters.none { it.id.getTag("job") != null })
    }

    @Test
    fun `skipped, lease lost, missing handler and store error each have their counter`() {
        val metrics = metrics()
        metrics.onSkipped("a", clock.instant())
        metrics.onLeaseLost(FakeContext())
        metrics.onHandlerMissing("a", "h")
        metrics.onStoreError("claimDue", IllegalStateException("x"))
        assertEquals(1.0, registry.get("travako.jobs.skipped").counter().count())
        assertEquals(1.0, registry.get("travako.jobs.lease.lost").counter().count())
        assertEquals(1.0, registry.get("travako.jobs.handler.missing").counter().count())
        assertEquals(1.0, registry.get("travako.store.errors").tag("operation", "claimDue").counter().count())
    }

    @Test
    fun `the orphaned gauge counts waiting jobs without a handler and refreshes every 30 seconds at most`() {
        metrics()
        travako.registerHandler("known", Job { })
        travako.schedule(jobSpec("a", "known") { schedule(Schedule.every(Duration.ofHours(1))) })
        travako.schedule(jobSpec("b", "unknown") { schedule(Schedule.every(Duration.ofHours(1))) })
        val gauge = registry.get("travako.jobs.orphaned").gauge()
        assertEquals(1.0, gauge.value())
        travako.schedule(jobSpec("c", "unknown") { schedule(Schedule.every(Duration.ofHours(1))) })
        assertEquals(1.0, gauge.value(), "cached")
        clock.advance(Duration.ofSeconds(31))
        assertEquals(2.0, gauge.value())
    }

    @Test
    fun `without a registry the listener does nothing and does not fail`() {
        val metrics = metrics(withRegistry = false)
        metrics.onStarted(FakeContext())
        metrics.onSucceeded(FakeContext(), Duration.ofSeconds(1))
        metrics.onStoreError("x", IllegalStateException())
        assertTrue(registry.meters.isEmpty())
    }

    private fun application(meters: MeterRegistry) = memoryRunner().withBean("report", ReportJob::class.java)
        .withBean(MeterRegistry::class.java, Supplier { meters })
        .withBean(JobSpec::class.java, Supplier { jobSpec("now", "report") { schedule(Schedule.once(Instant.now())) } })

    @Test
    fun `in an application a job run is published`() {
        val shared = SimpleMeterRegistry()
        application(shared).run { ctx ->
            assertNotNull(ctx.getBean("travakoMetrics"))
            waitUntil(message = "the execution is timed") {
                shared.find("travako.jobs.executions").timer()?.count()?.let { it > 0 } == true
            }
        }
    }

    @Test
    fun `metrics enabled false publishes nothing and adds no listener`() {
        val off = SimpleMeterRegistry()
        application(off).withPropertyValues("arkitik.travako.metrics.enabled=false").run { ctx ->
            assertTrue(ctx.getBeansOfType(TravakoListener::class.java).isEmpty())
            assertTrue(off.meters.isEmpty())
        }
    }
}
