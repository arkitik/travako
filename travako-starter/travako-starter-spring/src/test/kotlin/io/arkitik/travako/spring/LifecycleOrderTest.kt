package io.arkitik.travako.spring

import io.arkitik.travako.store.memory.InMemoryStore
import org.springframework.boot.web.server.context.WebServerGracefulShutdownLifecycle
import org.springframework.context.SmartLifecycle
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals

/**
 * FR-001 and the shutdown order. The probes stand for the web server's two lifecycles: the graceful shutdown at the
 * real phase of spring-boot-web-server (read from its public constant) and the server's own start and stop at
 * `DEFAULT_PHASE - 2048` (that class is package-private; the literal is the value of 4.0.5, and the constant check
 * below fails when the graceful phase moves). The engine must stop after both, and before the pool is destroyed.
 */
internal class LifecycleOrderTest {
    private val gracefulPhase = WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE
    private val webServerPhase = SmartLifecycle.DEFAULT_PHASE - 2048

    @Test
    fun `the web server phases are the ones this order is written against`() {
        assertEquals(SmartLifecycle.DEFAULT_PHASE - 1024, gracefulPhase)
    }

    @Test
    fun `the engine starts before the web server, closes after its stop and before the pool is destroyed`() {
        val events = CopyOnWriteArrayList<String>()
        val webServer = Supplier<SmartLifecycle> { PhaseProbe("web server", webServerPhase, events) }
        val graceful = Supplier<SmartLifecycle> { PhaseProbe("web graceful", gracefulPhase, events) }
        val pool = Supplier<PoolProbe> { PoolProbe(events) }
        memoryRunner(RecordingStore(InMemoryStore(), events))
            .withBean("webServer", SmartLifecycle::class.java, webServer)
            .withBean("webGraceful", SmartLifecycle::class.java, graceful)
            .withBean("pool", PoolProbe::class.java, pool)
            .run { assertEquals(listOf("engine start", "web server start", "web graceful start"), events) }
        assertEquals(
            listOf(
                "engine start", "web server start", "web graceful start",
                "web graceful stop", "web server stop", "engine stop", "pool closed",
            ),
            events,
        )
    }
}
