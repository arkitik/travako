package io.arkitik.travako.sample.plain.exposed

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.exposed.ExposedStore
import io.arkitik.travako.store.exposed.ExposedStoreConfig
import io.arkitik.travako.store.exposed.SchemaMode
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample.plain")

private val HEARTBEAT_EVERY: Duration = Duration.ofSeconds(5)
private val RUN_AFTER: Duration = Duration.ofSeconds(10)

/** A scheduler node built by hand: a connection pool, the database store and the engine. No Spring. */
public fun main() {
    val dataSource = dataSource()
    // Sample only: the store creates its tables. Production: the Liquibase module and SchemaMode.VALIDATE.
    val store = ExposedStore(dataSource, ExposedStoreConfig(schemaMode = SchemaMode.CREATE))

    val travako = TravakoEngine.builder()
        .cluster("sample-plain")
        .store(store)
        // Handlers: the code to run, found by name.
        .handler("heartbeatLog") { context -> log.info("heartbeat-log ran on {}", context.runnerId) }
        .handler("report") { context -> log.info("report {} ran", context.params["reportId"]) }
        // Declared jobs: created or updated when the engine starts.
        .job(JobSpec.builder("heartbeat-log", "heartbeatLog").schedule(Schedule.every(HEARTBEAT_EVERY)).build())
        .build()

    val stopped = CountDownLatch(1)
    Runtime.getRuntime().addShutdownHook(
        Thread {
            // Running jobs are handed back first, then the pool is closed.
            travako.close()
            dataSource.close()
            stopped.countDown()
        },
    )
    travako.start()

    // A job registered while the application is running.
    travako.schedule(
        JobSpec.builder("report-42", "report")
            .schedule(Schedule.once(Instant.now().plus(RUN_AFTER)))
            .param("reportId", "42")
            .build(),
    )
    log.info("started; press Ctrl+C to stop")
    stopped.await()
}

private fun dataSource(): HikariDataSource = HikariDataSource(
    HikariConfig().apply {
        jdbcUrl = env("TRAVAKO_DB_URL", "jdbc:postgresql://localhost:5432/arkitik_travako")
        username = env("TRAVAKO_DB_USER", "arkitik_travako")
        // A default for the local test database only.
        password = env("TRAVAKO_DB_PASSWORD", "arkitik_travako")
    },
)

private fun env(name: String, default: String): String = System.getenv(name) ?: default
