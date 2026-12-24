package io.arkitik.travako.engine.loop

import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.PriorityQueue

/** A [TaskScheduler] on virtual time: tasks run when the test advances the [MutableClock] (research R7). */
internal class ManualScheduler(private val clock: MutableClock) : TaskScheduler {
    private class Entry(val at: Instant, val order: Long, val task: Runnable) {
        var cancelled = false
    }

    private val queue = PriorityQueue<Entry>(compareBy({ it.at }, { it.order }))
    private var counter = 0L

    override fun schedule(delay: Duration, task: Runnable): Cancellable {
        val entry = Entry(clock.instant().plus(delay), counter++, task)
        queue.add(entry)
        return Cancellable { entry.cancelled = true }
    }

    /** Moves time forward, running every task that falls due on the way, in order. */
    fun advance(duration: Duration) {
        val target = clock.instant().plus(duration)
        while (queue.peek()?.at?.isAfter(target) == false) {
            val next = queue.poll()
            if (next.at.isAfter(clock.instant())) clock.set(next.at)
            if (!next.cancelled) next.task.run()
        }
        clock.set(target)
    }

    fun pending(): Int = queue.count { !it.cancelled }
}
