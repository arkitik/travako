package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicReference

private val REFRESH_AFTER: Duration = Duration.ofSeconds(1)

/** The measuring error of a normal round trip is far smaller; more than this is a correction of the database clock. */
private val LARGEST_HOLD: Duration = Duration.ofSeconds(1)

/**
 * The database clock. [read] asks the database for its time; the answer is cached and moved forward by the local
 * monotonic clock for one second, so `now()` is not a query per call (design 6.4). The node's wall clock is never used.
 */
internal class DbClock(
    private val read: () -> Instant,
    private val nanoTime: () -> Long = System::nanoTime,
) : StoreClock {
    private val log = LoggerFactory.getLogger(DbClock::class.java)

    private class Sample(val database: Instant, val nanos: Long)

    private val sample = AtomicReference<Sample?>()
    private val last = AtomicReference(Instant.EPOCH)

    /**
     * Never a little earlier than an answer already given, so the measuring error of a refresh cannot make time run
     * backwards. When the database is earlier by more than [LARGEST_HOLD], its clock was set back: it is followed,
     * since a node that kept the old time would take the live leases of the other nodes for expired.
     */
    override fun now(): Instant {
        val time = current()
        return last.updateAndGet { if (it.minus(LARGEST_HOLD).isAfter(time)) time else maxOf(it, time) }
    }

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
        sample.getAndSet(Sample(database, middle))?.let { warnIfSetBack(it, database, middle) }
        return database.plus(Duration.ofNanos(after - middle))
    }

    private fun warnIfSetBack(known: Sample, database: Instant, nanos: Long) {
        val back = Duration.between(database, known.database.plusNanos(nanos - known.nanos))
        if (back > LARGEST_HOLD) log.warn("The database clock went back by {} ms; following it", back.toMillis())
    }
}
