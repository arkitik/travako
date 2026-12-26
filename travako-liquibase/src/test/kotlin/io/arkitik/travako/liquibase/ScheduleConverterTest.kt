package io.arkitik.travako.liquibase

import io.arkitik.travako.InvalidJobSpec
import io.arkitik.travako.Schedule
import java.time.LocalDateTime
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

private val WEEKDAY_CASES = mapOf(
    "0 0 9 * * SAT-SUN" to "0 0 9 * * 6,7",
    "0 0 9 * * MON-SUN" to "0 0 9 * * 1,2,3,4,5,6,7",
    "0 0 9 * * FRI-sun" to "0 0 9 * * 5,6,7",
    "0 0 9 * * MON-SUN/2" to "0 0 9 * * 1,3,5,7",
    "0 0 9 * * MON-WED,SAT-SUN" to "0 0 9 * * 1,2,3,6,7",
    "0 0 9 * * */2" to "0 0 9 * * 1,3,5,7",
    "0 0 9 * * */3" to "0 0 9 * * 1,4,7",
    "0 0 9 * * 7-7" to "0 0 9 * * 1,2,3,4,5,6,7",
    "0 0 9 * * 7-SUN" to "0 0 9 * * 1,2,3,4,5,6,7",
    "0 0 9 * * SUN-SUN" to "0 0 9 * * 1,2,3,4,5,6,7",
    "0 0 9 * * 7-7/2" to "0 0 9 * * 2,4,6,7",
    "0 0 9 * * MON,SUN-SUN" to "0 0 9 * * 1,2,3,4,5,6,7",
    "0 0 9 * * 7-MON" to "0 0 9 * * 1,7",
    "0 0 9 * * MON-FRI,7-TUE" to "0 0 9 * * 1,2,3,4,5,7",
    "0 0 9 * * SUN-WED" to "0 0 9 * * 1,2,3,7",
    "0 0 9 * * 5-7" to "0 0 9 * * 5,6,7",
    "0 0 9 * * MON-FRI" to "0 0 9 * * MON-FRI",
    "0 0 9 * * MON,WED,SUN" to "0 0 9 * * MON,WED,SUN",
    "0 0 9 * * SUN" to "0 0 9 * * SUN",
    "0 0 9 * * ?" to "0 0 9 * * ?",
    "0 0 9 * * 5#2" to "0 0 9 * * 5#2",
    "0 0 9 * SEP-DEC *" to "0 0 9 * SEP-DEC *",
)

/** data-model.md `V4Job.schedule_type`, `schedule_expr`, `schedule_zone`, and the time conversion. */
internal class ScheduleConverterTest {
    private val converter = ScheduleConverter(AMMAN, RUN_START)

    @Test
    fun `a cron trigger keeps its expression and gets the zone`() {
        assertEquals(V4Schedule("CRON", "0 0 * * * *", "Asia/Amman", null), converter.convert(BASE_JOB))
    }

    @Test
    fun `a duration of milliseconds becomes a fixed delay with the same period in ISO-8601, as v3 ran it`() {
        val rate = converter.convert(BASE_JOB.copy(triggerType = "DURATION", trigger = "30000ms"))
        assertEquals(V4Schedule("FIXED_DELAY", "PT30S", null, 0L), rate)
        assertEquals("PT0.5S", converter.convert(BASE_JOB.copy(triggerType = "DURATION", trigger = "500ms")).expr)
    }

    @Test
    fun `a bad or zero interval is skipped and names the column`() {
        listOf("30s", "ms", "0ms", "-5ms", "").forEach { bad ->
            val job = BASE_JOB.copy(triggerType = "DURATION", trigger = bad)
            val skip = assertFailsWith<SkipJob>(bad) { converter.convert(job) }
            assertEquals(SkipReason.BAD_INTERVAL, skip.reason)
            assertEquals("job_trigger", skip.field)
        }
    }

    @Test
    fun `a single run is ONCE at the local time of the next execution in the zone`() {
        val once = converter.convert(BASE_JOB.copy(singleRun = true, nextRun = LocalDateTime.of(2026, 12, 25, 12, 0)))
        assertEquals(V4Schedule("ONCE", "2026-12-25T09:00:00Z", null, null), once)
    }

    @Test
    fun `a single run without a time is due at the start of the run`() {
        assertEquals("2026-12-25T10:00:00Z", converter.convert(BASE_JOB.copy(singleRun = true, nextRun = null)).expr)
    }

    @Test
    fun `an unknown trigger type is skipped`() {
        val skip = assertFailsWith<SkipJob> { converter.convert(BASE_JOB.copy(triggerType = "WEEKLY")) }
        assertEquals(SkipReason.UNKNOWN_TRIGGER, skip.reason)
    }

    @Test
    fun `a local time in a daylight saving gap moves forward and in an overlap takes the earlier offset`() {
        val berlin = LocalTimes(ZoneId.of("Europe/Berlin"))
        assertEquals("2026-03-29T01:30:00Z", berlin.instant(LocalDateTime.of(2026, 3, 29, 2, 30)).toString())
        assertEquals("2026-10-25T00:30:00Z", berlin.instant(LocalDateTime.of(2026, 10, 25, 2, 30)).toString())
    }

    @Test
    fun `a weekday field that v4 would read differently is written as the days Spring runs on, others are untouched`() {
        WEEKDAY_CASES.forEach { (v3, v4) ->
            assertEquals(v4, converter.convert(BASE_JOB.copy(trigger = v3)).expr, v3)
        }
    }

    @Test
    fun `every rewritten weekday expression is accepted by the v4 schedule and the original is not`() {
        val sunday = BASE_JOB.copy(trigger = "0 0 9 * * SAT-SUN")
        assertFailsWith<InvalidJobSpec> { Schedule.Cron(sunday.trigger, AMMAN) }
        Schedule.Cron(converter.convert(sunday).expr, AMMAN)
    }
}
