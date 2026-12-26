package io.arkitik.travako.store.exposed

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class DamagedRowsTest {
    private var nanos = 0L
    private val rows = DamagedRows { nanos }

    @Test
    fun `a damaged row is logged once and kept out of the candidates for the quarantine`() {
        assertTrue(rows.report("c", "bad", "x"))
        assertFalse(rows.report("c", "bad", "x"))
        assertFalse(rows.report("c", "bad", "x"))
        assertEquals(listOf("bad"), rows.keys("c"))
        assertEquals(emptyList(), rows.keys("other"))
    }

    @Test
    fun `after the quarantine the row is tried again and logged again if it is still damaged`() {
        rows.report("c", "bad", "x")
        nanos += Duration.ofMinutes(6).toNanos()
        assertEquals(emptyList(), rows.keys("c"))
        assertTrue(rows.report("c", "bad", "x"))
    }

    @Test
    fun `the registry stays bounded`() {
        repeat(1000) { rows.report("c", "bad$it", "x") }
        assertTrue(rows.keys("c").size <= 500)
    }
}
