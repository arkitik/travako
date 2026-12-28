package io.arkitik.travako.sample.plain.memory

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.memory.InMemoryStore
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch

private val log = LoggerFactory.getLogger("io.arkitik.travako.sample.plain.memory")

private val HEARTBEAT_EVERY: Duration = Duration.ofSeconds(5)
private val RUN_AFTER: Duration = Duration.ofSeconds(10)

/**
 * The same node without a database. Jobs live in this process only: they are gone when it stops, and a second process
 * does not share them. For trying things out and for tests.
 */
public fun main() {
    val travako = TravakoEngine.builder()
        .cluster("sample-memory")
        .store(InMemoryStore())
        .handler("heartbeatLog") { context -> log.info("heartbeat-log ran on {}", context.runnerId) }
        .handler("report") { context -> log.info("report {} ran", context.params["reportId"]) }
        .job(JobSpec.builder("heartbeat-log", "heartbeatLog").schedule(Schedule.every(HEARTBEAT_EVERY)).build())
        .build()

    val stopped = CountDownLatch(1)
    Runtime.getRuntime().addShutdownHook(
        Thread {
            travako.close()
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
