package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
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
import kotlin.test.Test
import kotlin.test.assertEquals

/** A lost lease counts once per run and the worker report ends it; the orphan gauge skips resolvable classes. */
internal class TravakoMetricsLeaseAndOrphanTest {
    private val registry = SimpleMeterRegistry()
    private val clock = MutableClock(Instant.parse("2026-01-01T00:00:00Z"))
    private val travako: Travako = TravakoEngine.builder().cluster("c").store(InMemoryStore(clock)).build()

    private fun metrics(resolves: (String) -> Boolean = { false }): TravakoMetrics {
        val registries = DefaultListableBeanFactory().apply { registerSingleton("r", registry) }
        val facades = DefaultListableBeanFactory().apply { registerSingleton("t", travako) }
        return TravakoMetrics(
            registries.getBeanProvider(MeterRegistry::class.java),
            OrphanCount(facades.getBeanProvider(Travako::class.java), clock, resolves),
        ).also { it.afterSingletonsInstantiated() }
    }

    private fun activeGauge() = registry.get("travako.workers.active").gauge()

    private fun lost() = registry.get("travako.jobs.lease.lost").counter().count()

    private fun fromOtherThread(block: () -> Unit) = Thread(block).also { it.start() }.join()

    @Test
    fun `heartbeat reports count the lease once and leave the run active, the worker report ends it`() {
        val metrics = metrics()
        val ctx = FakeContext(fence = 7)
        metrics.onStarted(ctx)
        repeat(5) { fromOtherThread { metrics.onLeaseLost(ctx) } }
        assertEquals(1.0, lost(), "five beats of one loss")
        assertEquals(1.0, activeGauge().value(), "the job ignores the cancel and still holds its worker")
        metrics.onLeaseLost(ctx)
        assertEquals(1.0, lost())
        assertEquals(0.0, activeGauge().value())
    }

    @Test
    fun `a later run of a re-created key with the same fence is a new loss`() {
        val metrics = metrics()
        val first = FakeContext(fence = 1, scheduledAt = clock.instant())
        metrics.onStarted(first)
        fromOtherThread { metrics.onLeaseLost(first) }
        val second = FakeContext(fence = 1, scheduledAt = clock.instant().plusSeconds(5))
        metrics.onStarted(second)
        fromOtherThread { metrics.onLeaseLost(second) }
        assertEquals(2.0, lost())
        assertEquals(2.0, activeGauge().value())
    }

    @Test
    fun `a lease lost after the run reported its end counts and does not take the active count below zero`() {
        val metrics = metrics()
        val ctx = FakeContext(fence = 3)
        metrics.onStarted(ctx)
        metrics.onSucceeded(ctx, Duration.ofSeconds(1))
        metrics.onLeaseLost(ctx)
        assertEquals(1.0, lost())
        assertEquals(0.0, activeGauge().value())
        metrics.onStarted(FakeContext(fence = 4))
        assertEquals(1.0, activeGauge().value())
    }

    @Test
    fun `a run that ends after its lease was lost does not count twice`() {
        val metrics = metrics()
        val ctx = FakeContext(fence = 5)
        metrics.onStarted(ctx)
        metrics.onLeaseLost(ctx)
        metrics.onFailed(ctx, IllegalStateException("interrupted"), willRetry = false)
        assertEquals(0.0, activeGauge().value())
    }

    @Test
    fun `an orphan behind more healthy jobs than a listing returns is counted`() {
        metrics()
        travako.registerHandler("known", Job { })
        val hourly = Schedule.every(Duration.ofHours(1))
        repeat(1_001) { travako.schedule(jobSpec("a$it", "known") { schedule(hourly) }) }
        travako.schedule(jobSpec("z", "unknown") { schedule(hourly) })
        assertEquals(1.0, registry.get("travako.jobs.orphaned").gauge().value())
    }

    @Test
    fun `the orphaned gauge does not count a class handler that a bean or the allow-list can create`() {
        val beans = DefaultListableBeanFactory().apply { registerSingleton("report", ReportJob()) }
        val fixtures = "io.arkitik.travako.spring.fixtures"
        metrics(resolves = BeanJobFactory(beans, listOf(fixtures))::resolves)
        listOf(ReportJob::class.java.name, "$fixtures.AllowedJob", "$fixtures.DoesNotExist").forEach {
            travako.schedule(jobSpec("k-$it", "class:$it") { schedule(Schedule.every(Duration.ofHours(1))) })
        }
        travako.schedule(jobSpec("plain", "unknown") { schedule(Schedule.every(Duration.ofHours(1))) })
        assertEquals(2.0, registry.get("travako.jobs.orphaned").gauge().value(), "DoesNotExist and unknown")
    }
}
