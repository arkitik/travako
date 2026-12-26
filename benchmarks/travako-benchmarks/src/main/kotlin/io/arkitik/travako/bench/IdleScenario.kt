package io.arkitik.travako.bench

private const val SECONDS_PER_MINUTE = 60.0
private const val IDLE_TARGET = 24.0
private const val IDLE_TOLERANCE = 1.1

/** What one idle node did: statements and writes per minute, and the threads it added. */
private class IdleNode(val perMinute: Double, val writesPerMinute: Double, val threads: Int)

private fun measureIdle(db: BenchDatabase, seconds: Int): IdleNode {
    val before = Thread.getAllStackTraces().keys
    db.node(mapOf("work" to Arrivals().handler)).use { node ->
        node.start()
        pause(WARMUP_MILLIS)
        val threads = Thread.getAllStackTraces().keys.count { it !in before && it.isAlive }
        val all = db.counter.count()
        val writes = db.counter.writeCount()
        pause(seconds * MILLIS)
        val minutes = seconds / SECONDS_PER_MINUTE
        return IdleNode(
            (db.counter.count() - all) / minutes, (db.counter.writeCount() - writes) / minutes, threads,
        )
    }
}

/**
 * Statements per node per minute while idle, with a handler registered (without one the node skips the candidate
 * query and understates), and the threads one node adds (design 13, rows 1 and 7).
 */
public fun idle(options: Options): List<Row> {
    BenchDatabase(options).use { db ->
        db.reset()
        val node = measureIdle(db, options.seconds)
        return listOf(
            Row(
                "Idle DB statements per node per minute (a handler registered)", one(node.perMinute),
                "about 24 (v3: 35-40)", node.perMinute <= IDLE_TARGET * IDLE_TOLERANCE,
            ),
            Row("  of which UPDATE/INSERT per minute", one(node.writesPerMinute), "not in the design", null),
            Row("Threads added by one node (workers 10)", "${node.threads}", "2 coordination + up to 10 workers", null),
        )
    }
}
