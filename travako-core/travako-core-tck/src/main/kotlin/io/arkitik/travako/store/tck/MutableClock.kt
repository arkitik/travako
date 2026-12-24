package io.arkitik.travako.store.tck

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicReference

/** A settable [Clock] for tests: time moves only when the test says so. Safe to share between threads. */
class MutableClock(
    initial: Instant = Instant.parse("2026-01-01T00:00:00Z"),
    private val zone: ZoneId = ZoneOffset.UTC,
) : Clock() {
    private val current = AtomicReference(initial)

    override fun getZone(): ZoneId = zone

    /** Returns a snapshot copy in the other zone; it does not follow later changes of this clock. */
    override fun withZone(zone: ZoneId): Clock = MutableClock(current.get(), zone)

    override fun instant(): Instant = current.get()

    fun set(instant: Instant) {
        current.set(instant)
    }

    fun advance(duration: Duration): Instant = current.updateAndGet { it.plus(duration) }
}
