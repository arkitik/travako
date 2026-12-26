package io.arkitik.travako.spring

import io.arkitik.travako.JobContext
import java.time.Duration
import java.util.Collections
import java.util.WeakHashMap

/**
 * What the metrics know about the runs of this node, one entry per run object the engine reports on (not per job key
 * and fence: a re-created key starts at fence 1 again). The engine passes the same context object to every event of a
 * run, so the entry is that object; the maps hold it weakly and a run that is gone leaves nothing behind.
 */
internal class RunLedger {
    private class Entry(val worker: Thread, val startedNanos: Long)

    private val runs = Collections.synchronizedMap(WeakHashMap<JobContext, Entry>())
    private val lost = Collections.synchronizedMap(WeakHashMap<JobContext, Boolean>())

    /**
     * How many runs have started and not ended: the occupied workers. A run whose worker thread is gone has ended, even
     * when no event said so (a run handed back at shutdown sends none, and the engine stops its threads on close), so
     * such runs are dropped here; a run whose thread is still alive, such as a job that ignores the cancel, stays.
     */
    fun active(): Int = synchronized(runs) {
        runs.values.removeIf { !it.worker.isAlive }
        runs.size
    }

    /** Called on the worker thread that is about to run [ctx]. */
    fun begin(ctx: JobContext) {
        runs[ctx] = Entry(Thread.currentThread(), System.nanoTime())
    }

    /** How long [ctx] has run, zero when it is not known. */
    fun took(ctx: JobContext): Duration =
        runs[ctx]?.let { Duration.ofNanos(System.nanoTime() - it.startedNanos) } ?: Duration.ZERO

    /** Ends [ctx]; an end that follows an earlier end changes nothing. */
    fun end(ctx: JobContext) {
        runs.remove(ctx)
    }

    /** True for the first report that [ctx] lost its lease: the heartbeat repeats its report at every beat. */
    fun firstLoss(ctx: JobContext): Boolean = lost.put(ctx, true) == null

    /** True when the calling thread is the one that ran [ctx], so the run is over and not just cancelled. */
    fun reportedByWorker(ctx: JobContext): Boolean = runs[ctx]?.worker === Thread.currentThread()
}
