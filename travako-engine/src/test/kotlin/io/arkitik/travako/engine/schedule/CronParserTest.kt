package io.arkitik.travako.engine.schedule

import java.time.LocalDateTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

internal class CronParserTest {
    private val parser = CronParser()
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
    fun `out of range and malformed values are rejected`() {
        assertFailsWith<IllegalArgumentException> { parser.parse("0 0 25 * * *") }
        assertFailsWith<IllegalArgumentException> { parser.parse("0 0 * * *") }
    }
}
