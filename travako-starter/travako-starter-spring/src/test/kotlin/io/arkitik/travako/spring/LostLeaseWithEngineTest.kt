package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.memory.InMemoryStore
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The real engine with a job that ignores its cancel: the lost lease counts once per run, the worker stays busy. */
internal class LostLeaseWithEngineTest {
    private val registry = SimpleMeterRegistry()
    private val release = CountDownLatch(1)
    private val starts = AtomicInteger()
    private val facades = DefaultListableBeanFactory()
    private val travako: Travako

    init {
        val registries = DefaultListableBeanFactory().apply { registerSingleton("r", registry) }
        val metrics = TravakoMetrics(
            registries.getBeanProvider(MeterRegistry::class.java),
            OrphanCount(facades.getBeanProvider(Travako::class.java), Clock.systemUTC()) { true },
            Duration.ofSeconds(30),
        )
        travako = TravakoEngine.builder().cluster("c").store(InMemoryStore()).workers(2).listener(metrics)
            .handler("stuck", Job { starts.incrementAndGet(); release.await(30, TimeUnit.SECONDS) })
            .config { heartbeatInterval = Duration.ofMillis(200); lease = Duration.ofSeconds(1) }.build()
        facades.registerSingleton("t", travako)
        metrics.afterSingletonsInstantiated()
        travako.start()
    }

    @AfterTest
    fun stop() {
        release.countDown()
        travako.close()
    }

    private fun lost() = registry.get("travako.jobs.lease.lost").counter().count()

    private fun active() = registry.get("travako.workers.active").gauge().value()

    private fun waitFor(what: String, check: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(15)
        while (!check() && System.nanoTime() < until) Thread.sleep(25)
        assertTrue(check(), what)
    }

    private fun runAndCancel(runs: Int) {
        travako.schedule(jobSpec("k", "stuck") { schedule(Schedule.once(Instant.now())) })
        waitFor("run $runs started") { starts.get() == runs }
        assertTrue(travako.cancel("k"))
    }

    @Test
    fun `one cancel of a job that ignores it counts one lost lease over many beats and keeps its worker active`() {
        runAndCancel(1)
        waitFor("the loss is reported") { registry.find("travako.jobs.lease.lost").counter() != null }
        Thread.sleep(1_500)
        assertEquals(1.0, lost(), "seven or more heartbeats saw the loss, the run is one")
        assertEquals(1.0, active(), "the job is still on its worker")
    }

    @Test
    fun `the same key re-created and lost again is a second loss and both runs hold a worker`() {
        runAndCancel(1)
        waitFor("first loss") { registry.find("travako.jobs.lease.lost").counter()?.count() == 1.0 }
        runAndCancel(2)
        waitFor("second loss") { registry.find("travako.jobs.lease.lost").counter()?.count() == 2.0 }
        Thread.sleep(800)
        assertEquals(2.0, lost())
        assertEquals(2.0, active())
        release.countDown()
        waitFor("both workers free") { active() == 0.0 }
        assertEquals(2.0, lost(), "the worker reports after the runs end do not count again")
    }
}
