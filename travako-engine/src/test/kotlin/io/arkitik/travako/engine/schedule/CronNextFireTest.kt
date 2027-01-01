package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class CronNextFireTest {
    private val fire = CronNextFire

    private fun next(expr: String, after: String, zone: String = "UTC"): Instant? =
        fire.after(Schedule.Cron(expr, ZoneId.of(zone)), Instant.parse(after))

    @Test
    fun `daily at two next match is strictly after the instant`() {
        assertEquals(Instant.parse("2026-01-01T02:00:00Z"), next("0 0 2 * * *", "2026-01-01T00:00:00Z"))
        assertEquals(Instant.parse("2026-01-02T02:00:00Z"), next("0 0 2 * * *", "2026-01-01T02:00:00Z"))
    }

    @Test
    fun `seconds steps`() {
        assertEquals(Instant.parse("2026-01-01T10:00:15Z"), next("*/15 * * * * *", "2026-01-01T10:00:07Z"))
        assertEquals(Instant.parse("2026-01-01T10:01:00Z"), next("*/15 * * * * *", "2026-01-01T10:00:45Z"))
    }

    @Test
    fun `month ends and leap day`() {
        assertEquals(Instant.parse("2026-02-01T00:00:00Z"), next("0 0 0 1 * *", "2026-01-31T12:00:00Z"))
        assertEquals(Instant.parse("2026-03-31T00:00:00Z"), next("0 0 0 31 * *", "2026-02-01T00:00:00Z"))
        assertEquals(Instant.parse("2028-02-29T00:00:00Z"), next("0 0 0 29 2 *", "2026-03-01T00:00:00Z"))
    }

    @Test
    fun `an expression that never matches gives null`() {
        assertNull(next("0 0 0 31 2 *", "2026-01-01T00:00:00Z"))
    }

    @Test
    fun `weekday names and ranges`() {
        assertEquals(Instant.parse("2026-01-05T09:00:00Z"), next("0 0 9 * * MON", "2026-01-01T00:00:00Z"))
        assertEquals(Instant.parse("2026-01-02T09:00:00Z"), next("0 0 9 ? * MON-FRI", "2026-01-01T10:00:00Z"))
        assertEquals(Instant.parse("2026-01-04T09:00:00Z"), next("0 0 9 * * 7", "2026-01-01T00:00:00Z"))
    }

    @Test
    fun `lists and ranges with steps`() {
        assertEquals(Instant.parse("2026-01-01T10:00:00Z"), next("0 0 8-18/2 * * *", "2026-01-01T09:00:00Z"))
        assertEquals(Instant.parse("2026-01-01T12:00:00Z"), next("0 0 8-18/2 * * *", "2026-01-01T10:00:00Z"))
        assertEquals(Instant.parse("2026-01-01T05:20:00Z"), next("0 5,20 5 * * *", "2026-01-01T05:05:00Z"))
    }

    @Test
    fun `a daylight saving gap fires at the first valid time after the gap`() {
        val gapDay = next("0 30 2 * * *", "2026-03-07T17:00:00Z", "America/New_York")
        assertEquals(Instant.parse("2026-03-08T07:30:00Z"), gapDay)
        assertEquals(Instant.parse("2026-03-09T06:30:00Z"), next("0 30 2 * * *", gapDay.toString(), "America/New_York"))
    }

    @Test
    fun `a daylight saving overlap fires once`() {
        val first = next("0 30 1 * * *", "2026-10-31T17:00:00Z", "America/New_York")
        assertEquals(Instant.parse("2026-11-01T05:30:00Z"), first)
        assertEquals(Instant.parse("2026-11-02T06:30:00Z"), next("0 30 1 * * *", first.toString(), "America/New_York"))
    }

    private fun fires(expr: String, zone: String, from: String, count: Int): List<Instant> =
        generateSequence(next(expr, from, zone)) { next(expr, it.toString(), zone) }.take(count).toList()

    private fun every(minutes: Long, first: String, count: Int): List<Instant> =
        List(count) { Instant.parse(first).plusSeconds(it * minutes * 60) }

    @Test
    fun `a job of every hour keeps its rhythm through the repeated hour`() {
        val newYork = "America/New_York"
        val berlin = "Europe/Berlin"
        assertEquals(every(20, "2026-11-01T05:00:00Z", 9), fires("0 */20 * * * *", newYork, "2026-11-01T04:59:00Z", 9))
        assertEquals(every(60, "2026-11-01T04:00:00Z", 5), fires("0 0 * * * *", newYork, "2026-11-01T03:59:00Z", 5))
        assertEquals(every(20, "2026-10-25T00:00:00Z", 9), fires("0 */20 * * * *", berlin, "2026-10-24T23:59:00Z", 9))
        assertEquals(every(60, "2026-10-24T23:00:00Z", 5), fires("0 0 0-23 * * *", berlin, "2026-10-24T22:59:00Z", 5))
    }

    @Test
    fun `the next fire is right from inside either pass of the repeated hour`() {
        val zone = "America/New_York"
        assertEquals(Instant.parse("2026-11-01T06:00:00Z"), next("0 */20 * * * *", "2026-11-01T05:45:00Z", zone))
        assertEquals(Instant.parse("2026-11-01T06:20:00Z"), next("0 */20 * * * *", "2026-11-01T06:05:00Z", zone))
    }

    @Test
    fun `a change of half an hour repeats only that half hour`() {
        val expected = listOf("2026-04-04T14:40:00Z", "2026-04-04T15:10:00Z", "2026-04-04T15:30:00Z")
        val fires = fires("0 */20 * * * *", "Australia/Lord_Howe", "2026-04-04T14:30:00Z", 3)
        assertEquals(expected.map(Instant::parse), fires)
    }

    @Test
    fun `a job of every second hour still fires once in an overlap`() {
        val fires = fires("0 0 */2 * * *", "Europe/Berlin", "2026-10-24T21:59:00Z", 3)
        val expected = listOf("2026-10-24T22:00:00Z", "2026-10-25T00:00:00Z", "2026-10-25T03:00:00Z")
        assertEquals(expected.map(Instant::parse), fires)
    }

    @Test
    fun `the default zone is UTC`() {
        val schedule = Schedule.Cron("0 0 2 * * *")
        assertEquals(Instant.parse("2026-01-01T02:00:00Z"), fire.after(schedule, Instant.parse("2026-01-01T00:00:00Z")))
    }
}
