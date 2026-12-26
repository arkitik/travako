package io.arkitik.travako.bench

private const val BASELINE_MILLIS = 20_000L
private const val FIRE_TARGET = 2.0
private const val FIRE_TOLERANCE = 1.25
private const val NONE = "not in the design"

/** Counter readings at one moment. */
private class Reading(
    val all: Long,
    val writes: Long,
    val noRows: Long,
    val nanos: Long,
)

private fun read(db: BenchDatabase): Reading {
    val c = db.counter
    return Reading(c.count(), c.writeCount(), c.noRowCount(), System.nanoTime())
}

private fun fireAll(cluster: Cluster, arrivals: Arrivals, runs: Int) {
    repeat(runs) { i ->
        val key = "fire-$i"
        arrivals.expect(key)
        cluster.scheduler.schedule(dueNow(key))
        arrivals.await(key)
    }
}

/**
 * What the cluster did per job fire beyond what it does when idle: the idle rate is measured first and taken off.
 * The node that schedules is not part of the cluster and is counted on its own.
 */
public fun fire(options: Options): List<Row> {
    BenchDatabase(options).use { db ->
        db.reset()
        val arrivals = Arrivals()
        Cluster(db, options.nodes, arrivals).use { cluster ->
            pause(WARMUP_MILLIS)
            val idleStart = read(db)
            pause(BASELINE_MILLIS)
            val idleEnd = read(db)
            fireAll(cluster, arrivals, options.runs)
            return rows(Readings(idleStart, idleEnd, read(db)), options.runs, db)
        }
    }
}

/** The readings before the idle period, after it (when the fires begin), and after the fires. */
private class Readings(val idleStart: Reading, val idleEnd: Reading, val end: Reading) {
    private fun seconds(from: Reading, to: Reading) = (to.nanos - from.nanos) / (MILLIS * MILLIS * MILLIS).toDouble()

    /** What the fires added to the counter chosen by [of], per fire, after the idle rate is taken off. */
    fun perFire(runs: Int, of: (Reading) -> Long): Double {
        val idleRate = (of(idleEnd) - of(idleStart)) / seconds(idleStart, idleEnd)
        return (of(end) - of(idleEnd) - idleRate * seconds(idleEnd, end)) / runs
    }
}

private fun rows(readings: Readings, runs: Int, db: BenchDatabase): List<Row> {
    val lost = readings.perFire(runs) { it.noRows }
    val winning = readings.perFire(runs) { it.writes } - lost
    return listOf(
        Row(
            "Winning claim + completion writes per job fire, whole cluster, net of idle", one(winning),
            "about 2 (one claim, one completion)", winning <= FIRE_TARGET * FIRE_TOLERANCE,
        ),
        Row(
            "Lost claim attempts (UPDATE that changed no row) per job fire, net of idle", one(lost),
            "design 13 allows them under contention; no number", null,
        ),
    ) + otherRows(readings, runs, db)
}

private fun otherRows(readings: Readings, runs: Int, db: BenchDatabase): List<Row> {
    val all = readings.perFire(runs) { it.all }
    val statements = db.schedulerCounter.count().toDouble() / runs
    return listOf(
        Row("All statements per job fire, whole cluster, net of idle", one(all), NONE, null),
        Row("Statements of schedule() on the node that schedules", one(statements), NONE, null),
    )
}
