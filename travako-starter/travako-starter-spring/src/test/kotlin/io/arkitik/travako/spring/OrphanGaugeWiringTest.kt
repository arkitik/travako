package io.arkitik.travako.spring

import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.micrometer.core.instrument.MeterRegistry
import io.micrometer.core.instrument.simple.SimpleMeterRegistry
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import java.time.Instant
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals

private const val FIXTURES = "io.arkitik.travako.spring.fixtures"

/** The metrics auto-configuration hands the class-handler rule to the orphan gauge: a resolvable class is no orphan. */
internal class OrphanGaugeWiringTest {
    private fun runner(vararg properties: String): ApplicationContextRunner =
        memoryRunner().withBean(MeterRegistry::class.java, Supplier { SimpleMeterRegistry() })
            .withPropertyValues(*properties)

    private fun orphans(runner: ApplicationContextRunner): Double {
        var orphans = -1.0
        runner.run { ctx ->
            val travako = ctx.getBean(Travako::class.java)
            val soon = Schedule.once(Instant.now().plusSeconds(3600))
            travako.schedule(jobSpec("allowed", "class:$FIXTURES.AllowedJob") { schedule(soon) })
            travako.schedule(jobSpec("absent", "class:$FIXTURES.DoesNotExist") { schedule(soon) })
            orphans = ctx.getBean(MeterRegistry::class.java).get("travako.jobs.orphaned").gauge().value()
        }
        return orphans
    }

    @Test
    fun `a class in an allowed package is not an orphan and a class that does not exist is`() {
        assertEquals(1.0, orphans(runner("arkitik.travako.class-handlers.instantiate-packages=$FIXTURES")))
    }

    @Test
    fun `with class handlers disabled both are orphans`() {
        assertEquals(2.0, orphans(runner("arkitik.travako.class-handlers.enabled=false")))
    }
}
