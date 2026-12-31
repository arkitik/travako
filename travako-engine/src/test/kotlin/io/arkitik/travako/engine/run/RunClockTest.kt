package io.arkitik.travako.engine.run

import io.arkitik.travako.store.StoreClock
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val START = Instant.parse("2026-01-01T00:00:00Z")

internal class RunClockTest {
    private var answer: Instant? = START
    private var nanos = 0L
    private val store = object : StoreClock {
        override fun now(): Instant = answer ?: error("clock down")
    }

    @Test
    fun `it gives the store's answer while the store can be read`() {
        val clock = RunClock(store) { nanos }
        answer = START.plusSeconds(90)
        assertEquals(START.plusSeconds(90), clock.now())
    }

    @Test
    fun `without the store it gives the first answer plus the time elapsed`() {
        val clock = RunClock(store) { nanos }
        answer = null
        nanos = 5_000_000_000
        assertEquals(START.plusSeconds(5), clock.now())
    }

    @Test
    fun `it cannot be made when the store cannot be read`() {
        answer = null
        assertFailsWith<IllegalStateException> { RunClock(store) { nanos } }
    }
}
