package io.arkitik.travako.spring

import io.arkitik.travako.StoreFailure
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.context.SmartLifecycle
import org.springframework.core.env.MapPropertySource
import org.springframework.core.env.StandardEnvironment
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** FR-001: handlers first, then the start; one graceful close at stop; a failed start is still closed. */
internal class TravakoLifecycleTest {
    private val beans = DefaultListableBeanFactory().apply { registerSingleton("report", ReportJob()) }
    private val budget = ShutdownBudget(StandardEnvironment(), Duration.ofSeconds(1))

    private fun engine(store: TravakoStore = InMemoryStore()): Travako =
        TravakoEngine.builder().cluster("c").store(store).build()

    @Test
    fun `start registers the job beans as handlers and then starts the engine`() {
        val travako = engine()
        assertEquals(emptySet(), travako.handlers())
        val lifecycle = TravakoLifecycle(travako, JobBeans(beans), budget)
        lifecycle.start()
        assertTrue(lifecycle.isRunning)
        assertEquals(setOf("report", "class:" + ReportJob::class.java.name), travako.handlers())
        assertFailsWith<IllegalStateException>("already started") { travako.start() }
        lifecycle.stop()
    }

    @Test
    fun `stop itself closes the engine, once, and only then runs the callback`() {
        // Nothing else closes the engine here, so a stop that forgets travako.close() leaves no 'engine stop'.
        val events = mutableListOf<String>()
        val lifecycle = TravakoLifecycle(engine(RecordingStore(InMemoryStore(), events)), JobBeans(beans), budget)
        lifecycle.start()
        assertEquals(listOf("engine start"), events)
        lifecycle.stop { events += "callback" }
        assertFalse(lifecycle.isRunning)
        assertEquals(listOf("engine start", "engine stop", "callback"), events)
        lifecycle.stop()
        assertEquals(listOf("engine start", "engine stop", "callback"), events)
    }

    @Test
    fun `a start that fails is propagated and the lifecycle still counts as running so that stop closes the engine`() {
        val down = object : TravakoStore by InMemoryStore() {
            override fun registerRunner(runner: RunnerInfo) = throw StoreFailure("the database is down")
        }
        val travako = engine(down)
        val lifecycle = TravakoLifecycle(travako, JobBeans(beans), budget)
        assertFailsWith<StoreFailure> { lifecycle.start() }
        assertTrue(lifecycle.isRunning)
        lifecycle.stop()
        assertFailsWith<IllegalStateException> { travako.start() }
    }

    @Test
    fun `the lifecycle phase is 100 below the web server's start and stop phase and it starts by itself`() {
        val lifecycle = TravakoLifecycle(engine(), JobBeans(beans), budget)
        assertEquals(SmartLifecycle.DEFAULT_PHASE - 2048 - 100, lifecycle.phase)
        assertTrue(lifecycle.isAutoStartup)
    }

    @Test
    fun `a shutdown timeout that is longer than the Spring phase timeout is tight and the defaults are not`() {
        fun tight(spring: String?, travako: Long): Boolean {
            val environment = StandardEnvironment()
            spring?.let {
                environment.propertySources.addFirst(
                    MapPropertySource("t", mapOf("spring.lifecycle.timeout-per-shutdown-phase" to it)),
                )
            }
            return ShutdownBudget(environment, Duration.ofSeconds(travako)).isTight()
        }
        assertFalse(tight(null, 30))
        assertTrue(tight(null, 31))
        assertFalse(tight(null, 20))
        assertFalse(tight("10s", 10))
        assertTrue(tight("10s", 11))
        assertFalse(tight("60s", 30))
    }
}
