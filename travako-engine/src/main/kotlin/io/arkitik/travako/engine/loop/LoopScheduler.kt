package io.arkitik.travako.engine.loop

import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.atomic.AtomicReference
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

/** Controls one running loop: wake it now or stop it. */
internal class LoopHandle(private val loop: Loop, private val scheduler: TaskScheduler) {
    private val log = LoggerFactory.getLogger(LoopHandle::class.java)
    private val pending = AtomicReference<Cancellable?>()
    private val tickLock = ReentrantLock()

    @Volatile
    private var stopped = false

    /** Runs the next tick now instead of at its planned time. */
    fun wake() = scheduleIn(Duration.ZERO)

    fun stop() {
        stopped = true
        pending.getAndSet(null)?.cancel()
    }

    private fun scheduleIn(delay: Duration) {
        if (stopped) return
        pending.getAndSet(scheduler.schedule(delay) { tick() })?.cancel()
    }

    // Suppressed on purpose: a loop must survive any failure of one tick.
    @Suppress("TooGenericExceptionCaught")
    private fun tick() {
        if (stopped) return
        val next = tickLock.withLock {
            try {
                loop.tick()
            } catch (e: Exception) {
                log.error("Loop tick failed", e)
                RETRY_AFTER_FAILURE
            }
        }
        scheduleIn(next)
    }
}
