package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

private val NOW = Instant.parse("2026-01-01T10:00:00Z")

internal class FixedRateNextFireTest {
    private val rate = Schedule.FixedRate(Duration.ofMinutes(10))
    private val fire = FixedRateNextFire

    @Test
    fun `next is the scheduled time plus the period when that is still ahead`() {
        assertEquals(NOW.plusSeconds(600), fire.next(rate, NOW, NOW))
    }

    @Test
    fun `a late run skips the missed slots without a burst`() {
        val late = NOW.plus(Duration.ofMinutes(35))
        assertEquals(NOW.plus(Duration.ofMinutes(40)), fire.next(rate, NOW, late))
        assertEquals(NOW.plus(Duration.ofMinutes(50)), fire.next(rate, NOW, NOW.plus(Duration.ofMinutes(40))))
    }
}

internal class FixedDelayNextFireTest {
    @Test
    fun `next is completion time plus delay`() {
        val delay = Schedule.FixedDelay(Duration.ofSeconds(30))
        assertEquals(NOW.plusSeconds(30), FixedDelayNextFire.next(delay, NOW))
    }
}

internal class OnceNextFireTest {
    @Test
    fun `once has no next fire`() {
        assertNull(OnceNextFire.next())
    }
}

internal class FirstFireTest {
    private val first = FirstFire

    @Test
    fun `first fire per kind`() {
        val delayed = Schedule.FixedRate(Duration.ofMinutes(1), Duration.ofSeconds(5))
        assertEquals(NOW.plusSeconds(5), first.of(delayed, NOW))
        assertEquals(NOW, first.of(Schedule.FixedDelay(Duration.ofMinutes(1)), NOW))
        assertEquals(Instant.parse("2026-01-01T11:00:00Z"), first.of(Schedule.Cron("0 0 * * * *"), NOW))
    }

    @Test
    fun `a once in the past is due immediately`() {
        val past = NOW.minusSeconds(3600)
        assertEquals(past, first.of(Schedule.Once(past), NOW))
    }
}

internal class NextFireCalculatorTest {
    private val calculator = NextFireCalculator

    @Test
    fun `an extremely long delay or period counts as a hundred years`() {
        val endless = Duration.ofSeconds(Long.MAX_VALUE)
        val century = NOW.plus(Duration.ofDays(36_500))
        assertEquals(century, calculator.next(Schedule.FixedDelay(endless), NOW, NOW))
        assertEquals(century, calculator.next(Schedule.FixedRate(endless), NOW, NOW))
        assertEquals(century, calculator.first(Schedule.FixedRate(Duration.ofMinutes(1), endless), NOW))
        assertEquals(century, calculator.first(Schedule.FixedDelay(Duration.ofMinutes(1), endless), NOW))
    }

    @Test
    fun `dispatches by schedule kind`() {
        assertEquals(NOW.plusSeconds(60), calculator.next(Schedule.FixedRate(Duration.ofMinutes(1)), NOW, NOW))
        val delay = Schedule.FixedDelay(Duration.ofMinutes(1))
        assertEquals(NOW.plusSeconds(60), calculator.next(delay, NOW.minusSeconds(5), NOW))
        assertNull(calculator.next(Schedule.Once(NOW), NOW, NOW))
    }

    @Test
    fun `cron next is computed after the later of scheduled time and now`() {
        val cron = Schedule.Cron("0 0 * * * *")
        val late = Instant.parse("2026-01-01T12:30:00Z")
        assertEquals(Instant.parse("2026-01-01T13:00:00Z"), calculator.next(cron, NOW, late))
        assertEquals(Instant.parse("2026-01-01T11:00:00Z"), calculator.first(cron, NOW))
    }
}
