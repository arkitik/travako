package io.arkitik.travako.engine.loop

import java.time.Duration
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** Something a scheduled task can be called off with. */
internal fun interface Cancellable {
    fun cancel()
}

/** Runs a task once after a delay. Production wraps an executor; tests use a manual one (research R7). */
internal fun interface TaskScheduler {
    fun schedule(delay: Duration, task: Runnable): Cancellable
}

internal class ExecutorTaskScheduler(private val executor: ScheduledExecutorService) : TaskScheduler {
    override fun schedule(delay: Duration, task: Runnable): Cancellable {
        val future = executor.schedule(task, delay.toMillis(), TimeUnit.MILLISECONDS)
        return Cancellable { future.cancel(false) }
    }
}
