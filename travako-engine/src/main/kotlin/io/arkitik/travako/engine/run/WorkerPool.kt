package io.arkitik.travako.engine.run

import java.time.Duration
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** Bounded worker slots on an [Executor]; [onFree] runs after every finished task (it wakes the poller). */
internal class WorkerPool(
    private val executor: Executor,
    private val size: Int,
    private val onFree: Runnable = Runnable {},
) {
    private val active = AtomicInteger()
    private val lock = ReentrantLock()
    private val idle = lock.newCondition()

    fun freeSlots(): Int = (size - active.get()).coerceAtLeast(0)

    fun submit(task: Runnable) {
        active.incrementAndGet()
        try {
            executor.execute { runAndRelease(task) }
        } catch (e: java.util.concurrent.RejectedExecutionException) {
            finished()
            throw e
        }
    }

    /** Waits until no task is running; false if [timeout] passed first. */
    fun awaitIdle(timeout: Duration): Boolean {
        var nanos = timeout.toNanos()
        lock.withLock {
            while (active.get() > 0) {
                if (nanos <= 0) return false
                nanos = idle.awaitNanos(nanos)
            }
        }
        return true
    }

    private fun runAndRelease(task: Runnable) {
        try {
            task.run()
        } finally {
            finished()
            onFree.run()
        }
    }

    private fun finished() {
        lock.withLock {
            active.decrementAndGet()
            idle.signalAll()
        }
    }
}
