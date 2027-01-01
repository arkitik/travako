package io.arkitik.travako.engine.loop

import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

private val RETRY_AFTER_FAILURE: Duration = Duration.ofSeconds(1)

/** Runs a [Loop] again and again on a [TaskScheduler]; ticks of one loop never overlap. */
internal class LoopScheduler(private val scheduler: TaskScheduler) {
    /** Starts [loop] with an immediate first tick. */
    fun start(loop: Loop): LoopHandle {
        val handle = LoopHandle(loop, scheduler)
        handle.wake()
        return handle
    }
}

/**
 * Controls one running loop: wake it now or stop it. A wake while a tick is running never takes a thread: it only
 * notes that the loop must run again, and the running tick plans that when it ends. Otherwise every wake during a
 * hung store call would park one more scheduler thread and starve the heartbeat.
 */
internal class LoopHandle(private val loop: Loop, private val scheduler: TaskScheduler) {
    private val log = LoggerFactory.getLogger(LoopHandle::class.java)
    private val scheduleLock = ReentrantLock()
    private var pending: Cancellable? = null
    private var ticking = false
    private var wakeAgain = false
    private val tickLock = ReentrantLock()

    @Volatile
    private var stopped = false

    /** Runs the next tick now instead of at its planned time. */
    fun wake() = scheduleLock.withLock {
        if (ticking) wakeAgain = true else scheduleIn(Duration.ZERO)
    }

    /** Plans no further tick; one that is already running goes on, see [awaitStopped]. */
    fun stop() {
        stopped = true
        scheduleLock.withLock {
            pending?.cancel()
            pending = null
        }
    }

    /**
     * Waits for a tick that is already running; false if it still runs after [wait], for example because the database
     * does not answer. Only after true does no store call of this loop follow.
     */
    fun awaitStopped(wait: Duration): Boolean {
        if (!tickLock.tryLock(wait.toMillis(), TimeUnit.MILLISECONDS)) return false
        tickLock.unlock()
        return true
    }

    private fun scheduleIn(delay: Duration) {
        // One lock around "cancel the old task, plan the new one": two racing callers must never cancel each
        // other's newer task, or the loop would be left with nothing planned.
        scheduleLock.withLock {
            if (stopped) return
            pending?.cancel()
            pending = scheduler.schedule(delay) { tick() }
        }
    }

    private fun begin(): Boolean = scheduleLock.withLock {
        if (stopped || ticking) return false
        ticking = true
        wakeAgain = false
        true
    }

    private fun end(planned: Duration): Duration = scheduleLock.withLock {
        ticking = false
        if (wakeAgain) Duration.ZERO else planned
    }

    // Suppressed on purpose: a loop must survive any failure of one tick.
    @Suppress("TooGenericExceptionCaught")
    private fun runTick(): Duration = tickLock.withLock {
        try {
            loop.tick()
        } catch (e: Exception) {
            log.error("Loop tick failed", e)
            RETRY_AFTER_FAILURE
        }
    }

    // Suppressed on purpose: an Error is logged here, then rethrown for the thread; it must not pass unseen.
    @Suppress("TooGenericExceptionCaught")
    private fun tick() {
        if (!begin()) return
        var next = RETRY_AFTER_FAILURE
        try {
            next = runTick()
        } catch (e: Error) {
            log.error("Loop tick failed with an error", e)
            throw e
        } finally {
            // Also after an Error: the loop must be marked idle and planned again, or wake() would never run it.
            scheduleLock.withLock { scheduleIn(end(next)) }
        }
    }
}
