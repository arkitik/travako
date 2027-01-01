package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.schedule.LongestWait
import java.util.concurrent.Future
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Enforces `JobSpec.timeout`: a run that outlasts it is marked timed out, cancelled and interrupted. */
internal class TimeoutWatch(private val timer: ScheduledExecutorService) {
    /** Starts watching [ctx]. The guard must be closed when the run ends. */
    fun watch(ctx: RunContext): Guard {
        val guard = Guard(ctx)
        val timeout = ctx.timeout ?: return guard
        guard.task = timer.schedule(guard::expire, LongestWait.cap(timeout).toNanos(), TimeUnit.NANOSECONDS)
        return guard
    }

    /** Expiry and close exclude each other, so that a late timer never interrupts a thread that moved on. */
    class Guard internal constructor(private val ctx: RunContext) {
        private var over = false
        internal var task: Future<*>? = null

        @Synchronized
        internal fun expire() {
            if (over) return
            over = true
            ctx.timedOut()
            ctx.cancel()
            ctx.interrupt()
        }

        /** Ends the watch and says whether the timeout fired first. */
        @Synchronized
        fun close(): Boolean {
            task?.cancel(false)
            val fired = over
            over = true
            return fired
        }
    }
}
