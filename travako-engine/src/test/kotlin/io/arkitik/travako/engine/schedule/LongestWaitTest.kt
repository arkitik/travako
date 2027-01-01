package io.arkitik.travako.engine.schedule

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

internal class LongestWaitTest {
    @Test
    fun `only a wait of more than a hundred years is shortened`() {
        val century = Duration.ofDays(36_500)
        assertEquals(century, LongestWait.cap(century))
        assertEquals(century, LongestWait.cap(century.plusNanos(1)))
        assertEquals(Duration.ZERO, LongestWait.cap(Duration.ZERO))
    }
}
