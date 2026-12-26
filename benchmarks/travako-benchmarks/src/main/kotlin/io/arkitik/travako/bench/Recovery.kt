package io.arkitik.travako.bench

import io.arkitik.travako.Job
import java.io.BufferedReader
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

private const val SETTLE_MILLIS = 1_000L
private const val CLAIMED = "CLAIMED"
private const val RECOVERY_LIMIT_MILLIS = 40_000L
private const val RECOVERY_WAIT_SECONDS = 120L
private const val CHILD_WAIT_SECONDS = 60L
private const val NANOS_PER_MILLI = 1_000_000L
private const val HOLD_MILLIS = 3_600_000L

/** Runs in the child JVM (`node` scenario): claims the job, announces it, then holds it until it is killed. */
public fun holdOneJob(options: Options) {
    BenchDatabase(options, shared = true).use { db ->
        val hold = Job {
            println(CLAIMED)
            System.out.flush()
            Thread.sleep(HOLD_MILLIS)
        }
        db.node(mapOf("work" to hold)).use {
            it.start()
            Thread.sleep(HOLD_MILLIS)
        }
    }
}

private fun flag(name: String, value: String?): List<String> = listOfNotNull(name.takeIf { value != null }, value)

private fun child(options: Options): Process {
    val java = System.getProperty("java.home") + "/bin/java"
    val args = listOf(java, "-cp", System.getProperty("java.class.path"), "io.arkitik.travako.bench.MainKt", "node") +
        listOf("--db", options.db) +
        flag("--url", options.url) + flag("--user", options.user)
    return ProcessBuilder(args).redirectErrorStream(true).start()
}

private fun awaitClaim(process: Process) {
    val reader: BufferedReader = process.inputStream.bufferedReader()
    val seen = CountDownLatch(1)
    Thread {
        reader.lineSequence().forEach { if (it.trim() == CLAIMED) seen.countDown() }
    }.also { it.isDaemon = true }.start()
    check(seen.await(CHILD_WAIT_SECONDS, TimeUnit.SECONDS)) { "the child node did not claim the job" }
}

/** Starts the parent node, kills the child, and returns the milliseconds until the parent ran the job, or null. */
private fun killAndWait(parent: io.arkitik.travako.Travako, process: Process, recovered: CountDownLatch): Long? {
    parent.start()
    val killed = System.nanoTime()
    process.destroyForcibly()
    val ok = recovered.await(RECOVERY_WAIT_SECONDS, TimeUnit.SECONDS)
    return if (ok) (System.nanoTime() - killed) / NANOS_PER_MILLI else null
}

private fun recoveryRow(millis: Long?): Row {
    val shown = millis?.let { "$it ms" } ?: "not recovered within $RECOVERY_WAIT_SECONDS s"
    val target = "at most lease + heartbeat (40000 ms)"
    return Row("Crashed-node recovery", shown, target, millis != null && millis <= RECOVERY_LIMIT_MILLIS)
}

/** Time from killing a node that holds a claim to another node running the job (design 13, row 4). */
public fun recovery(options: Options): List<Row> {
    BenchDatabase(options, shared = true).use { db ->
        db.reset()
        val recovered = CountDownLatch(1)
        val parent = db.node(mapOf("work" to Job { recovered.countDown() }))
        val process = child(options)
        try {
            pause(SETTLE_MILLIS)
            parent.schedule(dueNow("recover-me"))
            awaitClaim(process)
            return listOf(recoveryRow(killAndWait(parent, process, recovered)))
        } finally {
            process.destroyForcibly()
            parent.close()
        }
    }
}
