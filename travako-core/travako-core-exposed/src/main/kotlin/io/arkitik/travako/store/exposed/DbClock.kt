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
    private val last = AtomicReference(Instant.MIN)

    /** Never earlier than an answer already given, so a refresh cannot make time run backwards. */
    override fun now(): Instant = last.updateAndGet { maxOf(it, current()) }

    private fun current(): Instant {
        val known = sample.get()
        if (known != null) {
            val elapsed = Duration.ofNanos(nanoTime() - known.nanos)
            if (elapsed < REFRESH_AFTER) return known.database.plus(elapsed)
        }
        return refresh()
    }

    /**
     * The database answered at some moment of the round trip, which is unknown, so the sample is anchored at the
     * middle of it: the error is at most half the round trip either way, and not the whole of it.
     */
    private fun refresh(): Instant {
        val before = nanoTime()
        val database = read()
        val after = nanoTime()
        val middle = before + (after - before) / 2
        sample.set(Sample(database, middle))
        return database.plus(Duration.ofNanos(after - middle))
    }
}
