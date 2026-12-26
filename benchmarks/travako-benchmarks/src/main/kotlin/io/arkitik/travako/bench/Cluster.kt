package io.arkitik.travako.bench

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import java.time.Instant

internal const val WARMUP_MILLIS = 5_000L
internal const val MILLIS = 1_000L

internal fun pause(millis: Long) = Thread.sleep(millis)

/** A one-time job due now, for the handler `work`. */
internal fun dueNow(key: String): JobSpec = JobSpec.builder(key, "work").schedule(Schedule.Once(Instant.now())).build()

/**
 * The nodes of a scenario: [nodes] are started and take part; [scheduler] is built but never started, so it cannot
 * claim a job and `schedule` on it does not wake the poller of a node that would run the job itself.
 */
internal class Cluster(db: BenchDatabase, count: Int, arrivals: Arrivals) : AutoCloseable {
    private val handlers = mapOf("work" to arrivals.handler)
    val nodes: List<Travako> = List(count) { db.node(handlers).also { node -> node.start() } }
    val scheduler: Travako = db.node(handlers, into = db.schedulerCounter)

    override fun close() {
        nodes.forEach { it.close() }
        scheduler.close()
    }
}
