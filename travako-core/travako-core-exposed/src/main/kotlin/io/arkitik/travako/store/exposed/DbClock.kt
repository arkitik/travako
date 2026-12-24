package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

private val REFRESH_AFTER: Duration = Duration.ofSeconds(1)

/**
 * The database clock. [read] asks the database for its time; the answer is cached and moved forward by the local
 * monotonic clock for one second, so `now()` is not a query per call (design 6.4). The node's wall clock is never used.
 */
internal class DbClock(
    private val read: () -> Instant,
    private val nanoTime: () -> Long = System::nanoTime,
) : StoreClock {
    private class Sample(val database: Instant, val nanos: Long)

    private val sample = AtomicReference<Sample?>()

    override fun now(): Instant {
        val current = sample.get()
        if (current != null) {
            val elapsed = Duration.ofNanos(nanoTime() - current.nanos)
            if (elapsed < REFRESH_AFTER) return current.database.plus(elapsed)
        }
        val before = nanoTime()
        val fresh = Sample(read(), before)
        sample.set(fresh)
        return fresh.database
    }
}
