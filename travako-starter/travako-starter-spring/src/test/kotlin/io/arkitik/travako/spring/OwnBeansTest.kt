package io.arkitik.travako.spring

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.memory.InMemoryStore
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.SmartLifecycle
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame

private val hourly = Schedule.every(Duration.ofHours(1))

/** Job specs declared as a list, a set and a single bean. */
@Configuration(proxyBeanMethods = false)
internal class DeclaredSpecs {
    @Bean
    fun listed(): List<JobSpec> = listOf(JobSpec("list-a", "h", hourly), JobSpec("list-b", "h", hourly))

    @Bean
    fun asSet(): Set<JobSpec> = setOf(JobSpec("set-a", "h", hourly))

    @Bean
    fun single(): JobSpec = JobSpec("single", "h", hourly)
}

/** FR-004, FR-008: job specs in collections are found, and the application's own beans win over the starter's. */
internal class OwnBeansTest {
    private fun own(): Travako = TravakoEngine.builder().cluster("own").store(InMemoryStore()).build()

    @Test
    fun `job specs declared as a list or a set are created like single job spec beans`() {
        memoryRunner().withUserConfiguration(DeclaredSpecs::class.java).run { ctx ->
            assertNull(ctx.startupFailure)
            val travako = ctx.getBean(Travako::class.java)
            listOf("list-a", "list-b", "set-a", "single").forEach { assertNotNull(travako.get(it), it) }
        }
    }

    @Test
    fun `an own Travako bean replaces the one the starter builds and is started by the lifecycle`() {
        val mine = own()
        memoryRunner().withBean(Travako::class.java, Supplier { mine }).run { ctx ->
            assertEquals(1, ctx.getBeansOfType(Travako::class.java).size)
            assertSame(mine, ctx.getBean(Travako::class.java))
            assertEquals(true, ctx.getBean("travakoLifecycle", SmartLifecycle::class.java).isRunning)
        }
    }

    @Test
    fun `an own bean named travakoLifecycle takes over the start so the starter does not start the engine`() {
        val mine = own()
        val noop = object : SmartLifecycle {
            override fun start() = Unit

            override fun stop() = Unit

            override fun isRunning(): Boolean = false
        }
        memoryRunner().withBean(Travako::class.java, Supplier { mine })
            .withBean("travakoLifecycle", SmartLifecycle::class.java, Supplier { noop }).run { ctx ->
                assertSame(noop, ctx.getBean("travakoLifecycle"))
                mine.start()
            }
    }

    @Test
    fun `a stopped context with an own Travako bean starts again without failing and runs no jobs`() {
        val mine = own()
        memoryRunner().withBean(Travako::class.java, Supplier { mine }).run { ctx ->
            val source = ctx.sourceApplicationContext as ConfigurableApplicationContext
            source.stop()
            source.start()
            assertFalse(ctx.getBean("travakoLifecycle", SmartLifecycle::class.java).isRunning)
            assertFalse(ctx.startupFailure != null)
        }
    }
}
