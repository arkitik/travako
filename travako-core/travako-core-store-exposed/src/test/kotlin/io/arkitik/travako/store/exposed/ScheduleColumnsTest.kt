package io.arkitik.travako.store.exposed

import io.arkitik.travako.Schedule
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

internal class ScheduleColumnsTest {
    private fun roundTrip(schedule: Schedule) = ScheduleColumns.of(schedule).toSchedule()

    @Test
    fun `every schedule kind comes back unchanged`() {
        listOf(
            Schedule.Cron("0 0/5 * * * *", ZoneId.of("Europe/Paris")),
            Schedule.FixedRate(Duration.ofMinutes(5), Duration.ofSeconds(7)),
            Schedule.FixedDelay(Duration.ofMillis(1500), Duration.ZERO),
            Schedule.Once(Instant.parse("2026-06-01T10:15:30.123Z")),
        ).forEach { assertEquals(it, roundTrip(it)) }
    }

    @Test
    fun `cron keeps its zone and has no initial delay, once has neither`() {
        val cron = ScheduleColumns.of(Schedule.Cron("0 0 * * * *", ZoneId.of("Asia/Amman")))
        assertEquals("Asia/Amman", cron.zone)
        assertNull(cron.initialDelayMs)
        assertNull(ScheduleColumns.of(Schedule.Once(Instant.EPOCH)).zone)
    }

    @Test
    fun `damaged columns are refused`() {
        listOf(
            ScheduleColumns("WEEKLY", "x", null, null),
            ScheduleColumns("CRON", "0 0 * * * *", null, null),
            ScheduleColumns("CRON", "not a cron", "UTC", null),
            ScheduleColumns("FIXED_RATE", "five minutes", null, 0),
            ScheduleColumns("ONCE", "yesterday", null, null),
            ScheduleColumns("FIXED_RATE", "PT0S", null, 0),
        ).forEach { assertFailsWith<IllegalArgumentException>(it.toString()) { it.toSchedule() } }
    }
}
