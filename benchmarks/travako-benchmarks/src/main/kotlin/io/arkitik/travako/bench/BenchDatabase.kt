package io.arkitik.travako.bench

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.arkitik.travako.Job
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.EngineConfig
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.exposed.ExposedStore
import io.arkitik.travako.store.exposed.ExposedStoreConfig
import io.arkitik.travako.store.exposed.SchemaMode

private const val POOL_SIZE = 20
private const val WORKERS = 10
internal const val CLUSTER = "bench"

/** The database of a scenario: a pool (counted), tables created by the store, and nodes built on it. */
public class BenchDatabase(options: Options, shared: Boolean = false) : AutoCloseable {
    /** What the nodes of the cluster executed. */
    public val counter: StatementCounter = StatementCounter()

    /** What the node that only schedules executed, so that it is not counted as part of the cluster. */
    public val schedulerCounter: StatementCounter = StatementCounter()
    private val pool = HikariDataSource(
        HikariConfig().apply {
            jdbcUrl = urlFor(options, shared)
            username = if (options.db == "postgres") options.user else "sa"
            password = if (options.db == "postgres") System.getenv("TRAVAKO_BENCH_DB_PASSWORD") else ""
            maximumPoolSize = POOL_SIZE
        },
    )

    /** Creates the tables if needed and empties them, so that each scenario starts clean. */
    public fun reset() {
        ExposedStore(pool, ExposedStoreConfig(schemaMode = SchemaMode.CREATE))
        pool.connection.use { c ->
            listOf("travako_job", "travako_runner").forEach { table ->
                c.createStatement().use { it.execute("DELETE FROM $table") }
            }
        }
    }

    private fun store(into: StatementCounter): TravakoStore =
        ExposedStore(countingSource(pool, into), ExposedStoreConfig(schemaMode = SchemaMode.NONE))

    /** A node of the cluster: its own store and engine, not started yet; its statements are counted in [into]. */
    public fun node(
        handlers: Map<String, Job>,
        config: EngineConfig = EngineConfig(),
        into: StatementCounter = counter,
    ): Travako {
        val builder = TravakoEngine.builder().cluster(CLUSTER).store(store(into)).workers(WORKERS).config(config)
        handlers.forEach { (name, job) -> builder.handler(name, job) }
        return builder.build()
    }

    override fun close() {
        pool.close()
    }

    private companion object {
        /** H2 in memory (a file when [shared], so that another process can join); PostgreSQL by `--url`. */
        fun urlFor(options: Options, shared: Boolean): String = when {
            options.url != null -> options.url
            options.db == "postgres" -> "jdbc:postgresql://localhost:5432/travako"
            shared -> "jdbc:h2:file:${System.getProperty("java.io.tmpdir")}/travako-bench;AUTO_SERVER=TRUE"
            else -> "jdbc:h2:mem:bench;DB_CLOSE_DELAY=-1"
        }
    }
}
