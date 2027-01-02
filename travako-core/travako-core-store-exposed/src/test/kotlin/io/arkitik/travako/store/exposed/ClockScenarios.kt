package io.arkitik.travako.store.exposed

import java.time.Duration
import java.time.Instant
import java.util.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val ZONES = listOf("UTC", "America/New_York", "Asia/Amman", "Asia/Kolkata", "Pacific/Chatham")
private val TOLERANCE: Duration = Duration.ofSeconds(60)

/**
 * The real database clock (`DbClock` over `DatabaseTime`, as an application builds it) on every database: it must be
 * right whatever the default zone of the JVM is, and due times come from it and not from the node (spec edge case:
 * the database zone differs; User Story 1, scenario 3).
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ClockScenarios(target: TestTarget) : ScenarioBase(target) {
    private fun inZone(zone: String, block: () -> Unit) {
        val previous = TimeZone.getDefault()
        try {
            TimeZone.setDefault(TimeZone.getTimeZone(zone))
            block()
        } finally {
            TimeZone.setDefault(previous)
        }
    }

    @Test
    fun `the database clock is right in a JVM zone that differs from the server zone`() {
        ZONES.forEach { zone ->
            inZone(zone) {
                val skew = Duration.between(Instant.now(), realStore().now()).abs()
                assertTrue(skew < TOLERANCE, "in $zone the store clock is $skew away from the real time")
            }
        }
    }

    @Test
    fun `the database clock keeps counting between reads`() {
        val store = realStore()
        val first = store.now()
        Thread.sleep(SLEEP_MS)
        val later = store.now()
        assertTrue(later >= first.plusMillis(SLEEP_MS / 2), "$first then $later")
    }

    @Test
    fun `stored times survive a default zone with daylight saving`() {
        val store = realStore()
        TimeZoneRoundTrip.check(store, "America/New_York")
        TimeZoneRoundTrip.check(store, "Asia/Kolkata")
    }

    @Test
    fun `due times are decided by the database clock`() {
        inZone("Asia/Amman") {
            val store = realStore()
            store.upsertJob(job("now", at = store.now()))
            store.upsertJob(job("later", at = store.now().plus(Duration.ofMinutes(10))))
            val result = store.claimDue(request())
            assertEquals(listOf("now"), result.claims.map { it.job.spec.key })
            assertTrue(result.nextWakeAt!!.isAfter(store.now().plus(Duration.ofMinutes(9))))
        }
    }

    private companion object {
        const val SLEEP_MS = 400L
    }
}

/** Two nodes around a correction of the database clock. The clock is a fake one, so H2 is enough. */
internal class ClockCorrectionScenarios : ScenarioBase(H2Target()) {
    private var nanos = 0L

    private fun node() = ExposedStore(StoreParts(target.dataSource, create, DbClock({ clock.instant() }, { nanos })))

    @Test
    fun `a node that was up before the database clock was set back does not take the jobs of another node`() {
        val before = node()
        before.now()
        clock.advance(Duration.ofMinutes(-5))
        nanos += Duration.ofSeconds(2).toNanos()
        val after = node()
        after.upsertJob(job("a", at = after.now()))
        assertEquals(1, after.claimDue(request(runner = "r2")).claims.size)
        assertEquals(0, before.reclaimExpired("c"), "the lease of r2 has just begun")
    }
}

internal class H2ClockScenarios : ClockScenarios(H2Target())
internal class PostgresClockScenarios : ClockScenarios(POSTGRES)
internal class MysqlClockScenarios : ClockScenarios(MYSQL)
internal class OracleClockScenarios : ClockScenarios(ORACLE)
