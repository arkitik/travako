package io.arkitik.travako.store.exposed

import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

internal class DbClockTest {
    private var databaseTime = Instant.parse("2026-01-01T00:00:00Z")
    private var nanos = 0L
    private var reads = 0
    private val clock = DbClock({ reads++; databaseTime }, { nanos })

    @Test
    fun `the first call reads the database`() {
        assertEquals(databaseTime, clock.now())
        assertEquals(1, reads)
    }

    @Test
    fun `calls within a second move the cached time forward without a query`() {
        clock.now()
        nanos = Duration.ofMillis(400).toNanos()
        databaseTime = databaseTime.plusSeconds(100)
        assertEquals(Instant.parse("2026-01-01T00:00:00.4Z"), clock.now())
        assertEquals(1, reads)
    }

    @Test
    fun `after a second the database is asked again`() {
        clock.now()
        nanos = Duration.ofMillis(1500).toNanos()
        databaseTime = Instant.parse("2026-01-01T00:00:02Z")
        assertEquals(databaseTime, clock.now())
        assertEquals(2, reads)
    }

    @Test
    fun `the sample is anchored in the middle of the round trip`() {
        val slow = DbClock({ nanos += Duration.ofMillis(100).toNanos(); databaseTime }, { nanos })
        assertEquals(databaseTime.plusMillis(50), slow.now())
        assertEquals(databaseTime.plusMillis(50), slow.now())
    }

    @Test
    fun `time never runs backwards at a refresh`() {
        clock.now()
        nanos = Duration.ofMillis(950).toNanos()
        val before = clock.now()
        nanos = Duration.ofMillis(1000).toNanos()
        databaseTime = Instant.parse("2026-01-01T00:00:00.9Z")
        val after = clock.now()
        assertEquals(2, reads)
        assertEquals(before, after)
    }
}
