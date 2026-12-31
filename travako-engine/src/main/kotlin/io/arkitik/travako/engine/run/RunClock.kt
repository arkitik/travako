package io.arkitik.travako.engine.run

import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Instant

/**
 * The store's time for one run. When the store cannot answer, its answer from the start of the run is moved on by the
 * monotonic clock, so that an outage never changes the outcome. The node's wall clock is never used. It only serves
 * the misfire check, the next fire and the retry backoff of its run; leases always take the store's own time.
 */
internal class RunClock(
    private val store: StoreClock,
    private val nanoTime: () -> Long = System::nanoTime,
) : StoreClock {
    private val log = LoggerFactory.getLogger(RunClock::class.java)

    // Read first, so that the elapsed time counts from the moment the store answered.
    private val started = store.now()
    private val startedNanos = nanoTime()

    // Suppressed on purpose: a custom store's clock may throw anything.
    @Suppress("TooGenericExceptionCaught")
    override fun now(): Instant = try {
        store.now()
    } catch (e: Exception) {
        log.warn("The store clock failed, using the time of the run's start plus the time elapsed", e)
        started.plusNanos(nanoTime() - startedNanos)
    }
}
