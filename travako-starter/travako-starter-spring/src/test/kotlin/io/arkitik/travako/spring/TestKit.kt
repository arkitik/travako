package io.arkitik.travako.spring

import io.arkitik.travako.JobContext
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import org.h2.jdbcx.JdbcDataSource
import org.springframework.boot.autoconfigure.AutoConfigurations
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.beans.factory.DisposableBean
import org.springframework.context.SmartLifecycle
import java.time.Instant
import java.util.concurrent.TimeUnit
import java.util.function.Supplier
import kotlin.test.assertTrue

/** The three auto-configurations, the cluster setting and short poll intervals so that jobs run in milliseconds. */
internal fun runner(): ApplicationContextRunner = ApplicationContextRunner()
    .withConfiguration(
        AutoConfigurations.of(
            TravakoStoreAutoConfiguration::class.java,
            TravakoAutoConfiguration::class.java,
            TravakoMetricsAutoConfiguration::class.java,
        ),
    )
    .withPropertyValues(
        "arkitik.travako.cluster=test",
        "arkitik.travako.poll.min-interval=10ms",
        "arkitik.travako.poll.max-interval=50ms",
    )

/** The same, with the in-memory store of the test kit as the application's own store bean. */
internal fun memoryRunner(store: TravakoStore = InMemoryStore()): ApplicationContextRunner =
    runner().withBean(TravakoStore::class.java, Supplier { store })

internal fun waitUntil(seconds: Long = 10, message: String = "condition", condition: () -> Boolean) {
    val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
    while (!condition() && System.nanoTime() < deadline) Thread.sleep(10)
    assertTrue(condition(), "$message did not hold within $seconds seconds")
}

/** The first cause in the chain of [failure] that has type [T]. */
internal inline fun <reified T : Throwable> causeOf(failure: Throwable?): T? =
    generateSequence(failure) { it.cause }.filterIsInstance<T>().firstOrNull()

/** The text of every message in the chain of [failure]. */
internal fun messages(failure: Throwable?): String =
    generateSequence(failure) { it.cause }.joinToString(" | ") { it.message.orEmpty() }

/** An H2 data source on [jdbcUrl] (inside `apply` the name `url` would be the data source's own property). */
internal fun h2Source(jdbcUrl: String): JdbcDataSource = JdbcDataSource().also { it.setURL(jdbcUrl) }

/** Writes `engine start` and `engine stop` to [events] when the engine registers and deregisters its runner. */
internal class RecordingStore(
    private val inner: TravakoStore,
    private val events: MutableList<String>,
) : TravakoStore by inner {
    override fun registerRunner(runner: RunnerInfo) {
        events += "engine start"
        inner.registerRunner(runner)
    }

    override fun deregisterRunner(cluster: String, runnerId: String): Int {
        events += "engine stop"
        return inner.deregisterRunner(cluster, runnerId)
    }
}

/** A lifecycle bean at a fixed phase that writes `<label> start` and `<label> stop` to [events]. */
internal class PhaseProbe(
    private val label: String,
    private val at: Int,
    private val events: MutableList<String>,
) : SmartLifecycle {
    private var up = false

    override fun start() {
        events += "$label start"
        up = true
    }

    override fun stop() {
        events += "$label stop"
        up = false
    }

    override fun isRunning(): Boolean = up

    override fun getPhase(): Int = at
}

/** Stands for the connection pool: writes `pool closed` to [events] when the context destroys it. */
internal class PoolProbe(private val events: MutableList<String>) : DisposableBean {
    override fun destroy() {
        events += "pool closed"
    }
}

/** A job context with the fields the metrics read. */
internal data class FakeContext(
    override val jobKey: String = "a",
    override val handler: String = "h",
    override val scheduledAt: Instant = Instant.now(),
    override val attempt: Int = 1,
    override val fence: Long = 1,
) : JobContext {
    override val params: Map<String, String> = emptyMap()
    override val runnerId: String = "r"
    override val idempotencyKey: String = "c/$jobKey/$scheduledAt"
    override val isCancelled: Boolean = false
}
