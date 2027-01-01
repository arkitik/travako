package io.arkitik.travako.engine

import io.arkitik.travako.engine.loop.LeaseSweep
import io.arkitik.travako.engine.loop.Loop
import io.arkitik.travako.engine.loop.LoopHandle
import io.arkitik.travako.engine.loop.LoopScheduler
import io.arkitik.travako.engine.loop.PollLoop
import io.arkitik.travako.engine.loop.PollWakeup
import io.arkitik.travako.engine.run.Completions
import io.arkitik.travako.engine.run.RunningJobs
import io.arkitik.travako.engine.run.WorkerPool
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Everything the runtime starts and stops. */
internal data class RuntimeParts(
    val runners: RunnerStore,
    val runner: () -> RunnerInfo,
    val declared: DeclaredJobSync,
    val loops: LoopScheduler,
    val poll: PollLoop,
    val background: List<Loop>,
    val wakeup: PollWakeup,
    /** Woken by the heartbeat, one of the background loops. */
    val sweep: LeaseSweep,
    val pool: WorkerPool,
    val running: RunningJobs,
    val completions: Completions,
    val shutdownTimeout: Duration,
    val lease: Duration,
    val executors: List<ExecutorService>,
    /** What this node will run, for the start log line. */
    val summary: () -> String,
)

private val CANCEL_GRACE: Duration = Duration.ofSeconds(2)
private val MAX_STORE_WAIT: Duration = Duration.ofSeconds(5)

/** The lifecycle of one node: start registers the runner and the poller, close shuts down gracefully (7.5). */
internal class TravakoRuntime(private val parts: RuntimeParts) {
    private val log = LoggerFactory.getLogger(TravakoRuntime::class.java)
    /** How long close() waits, three times at most, for a store that does not answer. */
    private val storeWait = minOf(MAX_STORE_WAIT, parts.lease)
    private val started = AtomicBoolean(false)
    private val closed = AtomicBoolean(false)
    private var poller: LoopHandle? = null
    private var registered: RunnerInfo? = null
    private var backgroundHandles: List<LoopHandle> = emptyList()

    fun start() {
        check(!closed.get()) { "Travako is closed" }
        check(started.compareAndSet(false, true)) { "Travako is already started" }
        val runner = parts.runner()
        parts.runners.registerRunner(runner)
        registered = runner
        parts.declared.sync()
        // The sweep first, so that the first heartbeat can already wake it.
        val sweep = parts.loops.start(parts.sweep).also { parts.sweep.attach(it) }
        backgroundHandles = parts.background.map { parts.loops.start(it) } + sweep
        poller = parts.loops.start(parts.poll).also { parts.wakeup.attach(it) }
        log.info("Travako runner {} started in cluster {}: {}", runner.runnerId, runner.cluster, parts.summary())
    }

    fun close() {
        if (!closed.compareAndSet(false, true)) return
        registered?.let { log.info("Travako runner {} stopping, {} jobs running", it.runnerId, parts.running.count()) }
        stop(listOfNotNull(poller))
        drain()
        stop(backgroundHandles)
        registered?.let { signOff(it) }
        parts.executors.forEach { it.shutdownNow() }
        registered?.let { log.info("Travako runner {} stopped", it.runnerId) }
    }

    private fun drain() {
        if (parts.pool.awaitIdle(parts.shutdownTimeout)) return
        log.warn("{} jobs still running after {}; cancelling them", parts.running.count(), parts.shutdownTimeout)
        parts.running.cancelAll()
        parts.pool.awaitIdle(CANCEL_GRACE)
    }

    /** Stops [loops] and waits at most [storeWait] for all their running ticks together. */
    private fun stop(loops: List<LoopHandle>) {
        loops.forEach { it.stop() }
        val end = System.nanoTime() + storeWait.toNanos()
        val stuck = loops.count { !it.awaitStopped(Duration.ofNanos((end - System.nanoTime()).coerceAtLeast(0))) }
        if (stuck > 0) log.warn("{} loops still wait for the store after {}; closing without them", stuck, storeWait)
    }

    /** The last store calls, on their own thread: a database that does not answer must not hold up the shutdown. */
    private fun signOff(runner: RunnerInfo) {
        val last = thread(isDaemon = true, name = "travako-close") {
            parts.completions.flush(storeReachable = false)
            deregister(runner)
        }
        last.join(storeWait.toMillis())
        if (last.isAlive) {
            log.warn("No answer from the store in {}; the jobs of this node are free when their leases end", storeWait)
        }
    }

    // Suppressed on purpose: shutdown must finish even if the store is down; the lease expiry then frees the jobs.
    @Suppress("TooGenericExceptionCaught")
    private fun deregister(runner: RunnerInfo) {
        try {
            parts.runners.deregisterRunner(runner.cluster, runner.runnerId)
        } catch (e: Exception) {
            log.warn("Could not deregister runner {}", runner.runnerId, e)
        }
    }
}
