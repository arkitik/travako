package io.arkitik.travako.engine.schedule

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
}
