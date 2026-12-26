package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals

/** The job of [ActiveWorkersRestartTest]: it waits for a release and honours the interrupt of a shutdown. */
@Configuration(proxyBeanMethods = false)
internal class BlockingJobConfiguration {
    @Bean
    fun blocker(): Job = Job {
        Blocker.starts.incrementAndGet()
        Blocker.release.await(30, TimeUnit.SECONDS)
    }
}

internal object Blocker {
    val starts = AtomicInteger()

    @Volatile var release = CountDownLatch(1)
}

/** A run handed back at shutdown sends no event: the active gauge must not keep it across restarts. */
internal class ActiveWorkersRestartTest {
    private val registry = SimpleMeterRegistry()

    private fun active() = registry.get("travako.workers.active").gauge().value()

    private fun restart(source: ConfigurableApplicationContext, round: Int) {
        source.stop()
        waitUntil(message = "the handed-back run leaves the gauge, round $round") { active() == 0.0 }
        source.start()
        waitUntil(message = "the job runs again, round $round") { Blocker.starts.get() == round + 2 }
        assertEquals(1.0, active(), "one job runs, round $round")
    }

    @Test
    fun `workers active does not grow over context restarts and is zero when the job has finished`() {
        Blocker.starts.set(0)
        Blocker.release = CountDownLatch(1)
        memoryRunner().withUserConfiguration(BlockingJobConfiguration::class.java)
            .withBean(MeterRegistry::class.java, Supplier { registry })
            .withPropertyValues("arkitik.travako.shutdown-timeout=300ms").run { ctx ->
                ctx.getBean(Travako::class.java)
                    .schedule(jobSpec("blocked", "blocker") { schedule(Schedule.once(Instant.now())) })
                waitUntil(message = "the job runs") { Blocker.starts.get() == 1 }
                repeat(3) { restart(ctx.sourceApplicationContext as ConfigurableApplicationContext, it) }
                Blocker.release.countDown()
                waitUntil(message = "the finished job leaves the gauge") { active() == 0.0 }
            }
    }
}
