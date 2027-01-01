package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class CronParserTest {
    private val parser = CronParser
    private val noon = LocalDateTime.of(2026, 1, 5, 12, 0, 0)

    @Test
    fun `a matching time has no jump`() {
        assertNull(parser.parse("0 0 12 * * MON").jumpFrom(noon))
    }

    @Test
    fun `a mismatching field jumps to the next time worth examining`() {
        assertEquals(noon.plusHours(1), parser.parse("0 0 13 * * *").jumpFrom(noon))
        assertEquals(LocalDateTime.of(2026, 1, 5, 13, 0, 0), parser.parse("0 0 1 * * *").jumpFrom(noon))
        assertEquals(LocalDateTime.of(2026, 2, 1, 0, 0, 0), parser.parse("0 0 12 * 3 *").jumpFrom(noon))
    }

    @Test
    fun `an expression knows whether its hour field accepts every hour`() {
        fun everyHour(hours: String) = parser.parse("0 0 $hours * * *").everyHour
        listOf("*", "?", "0-23", "*/1", "0-11,12-23").forEach { assertTrue(everyHour(it), it) }
        listOf("*/2", "1-23", "0").forEach { assertFalse(everyHour(it), it) }
    }

    @Test
    fun `out of range and malformed values are rejected`() {
        assertFailsWith<IllegalArgumentException> { parser.parse("0 0 25 * * *") }
        assertFailsWith<IllegalArgumentException> { parser.parse("0 0 * * *") }
    }

    @Test
    fun `it reads every expression a schedule accepts and refuses the values a schedule refuses`() {
        val names = "JAN FEB MAR APR MAY JUN JUL AUG SEP OCT NOV DEC SUN MON TUE WED THU FRI SAT".split(' ')
        val values = (0..60).map { it.toString() } + names
        val forms = listOf("*", "?", "*/2", "3/2", "1-5", "1-5/2", "1,3", "mon", "MON-FRI", "JAN-MAR/2", "FEB,5")
        repeat(6) { field ->
            (values + forms).forEach { text ->
                val cron = List(6) { if (it == field) text else "*" }.joinToString(" ")
                val accepted = runCatching { Schedule.cron(cron) }.isSuccess
                val read = runCatching { parser.parse(cron) }.isSuccess
                if (accepted || text in values) assertEquals(accepted, read, cron)
            }
        }
    }
}
