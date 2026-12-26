package io.arkitik.travako.bench

import io.arkitik.travako.Travako
import kotlin.random.Random

private const val NANOS_PER_MILLI = 1_000_000L
private const val LATENCY_TARGET_MILLIS = 5_000L
private const val P50 = 50
private const val P95 = 95
private const val SPREAD_MILLIS = 5_000

/** The time from `schedule` on [scheduler] to the handler starting on any node, at a random phase of the polls. */
private fun latencies(scheduler: Travako, arrivals: Arrivals, runs: Int, label: String): List<Long> =
    (0 until runs).map { i ->
        val key = "$label-$i"
        pause(Random.nextLong(SPREAD_MILLIS.toLong()))
        arrivals.expect(key)
        val before = System.nanoTime()
        scheduler.schedule(dueNow(key))
        (arrivals.await(key) - before) / NANOS_PER_MILLI
    }

private fun summary(millis: List<Long>): String =
    "${percentile(millis, P50)} / ${percentile(millis, P95)} / ${millis.max()}"

/**
 * Change latency across nodes (design 13, row 3): the job is scheduled from a node that cannot claim it, so another
 * node has to find it by polling. A second row, labelled, schedules on a started node: it wakes its own poller.
 */
public fun latency(options: Options): List<Row> {
    BenchDatabase(options).use { db ->
        db.reset()
        val arrivals = Arrivals()
        Cluster(db, options.nodes, arrivals).use { cluster ->
            pause(WARMUP_MILLIS)
            val across = latencies(cluster.scheduler, arrivals, options.runs, "across")
            val same = latencies(cluster.nodes.first(), arrivals, options.runs, "same")
            return latencyRows(across, same)
        }
    }
}

private fun latencyRows(across: List<Long>, same: List<Long>): List<Row> = listOf(
    Row(
        "Change latency across nodes p50 / p95 / max (ms)", summary(across),
        "up to poll.max-interval (5000)", percentile(across, P95) <= LATENCY_TARGET_MILLIS,
    ),
    Row(
        "Same-node scheduling p50 / p95 / max (ms), the node wakes its own poller", summary(same),
        "not a design target", null,
    ),
)
