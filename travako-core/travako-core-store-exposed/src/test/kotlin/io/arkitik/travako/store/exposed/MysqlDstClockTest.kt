package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.BeforeEach
import java.sql.Connection
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * MySQL's clock in the repeated hour of a daylight saving end, with a session zone that is not UTC. The server time is
 * pinned (`SET timestamp`) to each of the two instants that share one local time, so that the hour can be tested at
 * any date.
 */
internal class MysqlDstClockTest {
    @BeforeEach
    fun docker() = MYSQL.require()

    private fun readAt(zone: String, at: Instant): Instant {
        val source = HookedDataSource(MYSQL.unpooled()).apply {
            onConnection { c: Connection ->
                c.createStatement().use {
                    it.execute("SET time_zone = '$zone'")
                    it.execute("SET timestamp = ${at.epochSecond}")
                }
            }
        }
        return DatabaseTime(Transactions(Database.connect(source))).read()
    }

    @Test
    fun `both instants of the repeated hour are read as themselves`() {
        listOf("2026-11-01T05:30:00Z", "2026-11-01T06:30:00Z", "2026-03-08T07:30:00Z").map(Instant::parse).forEach {
            val read = readAt("America/New_York", it)
            assertTrue(Duration.between(it, read).abs() < Duration.ofSeconds(2), "$it was read as $read")
        }
    }

    @Test
    fun `the zones of the other tests give the right time too`() {
        val at = Instant.parse("2026-10-25T01:30:00Z")
        listOf("Europe/Berlin", "Asia/Kolkata", "Pacific/Chatham", "Asia/Amman").forEach {
            val read = readAt(it, at)
            assertTrue(Duration.between(at, read).abs() < Duration.ofSeconds(2), "$it: $at was read as $read")
        }
    }
}
