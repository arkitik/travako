package io.arkitik.travako.liquibase

import org.junit.jupiter.api.Tag
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals

/** SC-003: one hundred thousand jobs. Tagged slow; run with -Pslow. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ScaleContract(target: MigrationTarget) : MigrationBase(target) {
    @Tag("slow")
    @Test
    fun `one hundred thousand jobs are migrated without error and the time is printed`() {
        val db = v3Database()
        db.update()
        val c = db.connection()
        val total = 100_000
        (0 until total step 5_000).forEach { first ->
            val rows = (first until first + 5_000).map { V3Row("job-$it", params = mapOf("n" to "$it")) }
            V3Schema.insert(c, rows, first = first)
        }
        val start = System.nanoTime()
        val report = MigrationRun(db.connection(), MigrationSettings(zone = AMMAN), Instant.now()).run()
        val seconds = (System.nanoTime() - start) / 1_000_000_000.0
        System.err.println("TRAVAKO: $dialect migrated $total jobs in $seconds s")
        assertEquals(total, report.migratedCount)
        assertEquals(total.toLong(), Probe.count(db.connection(), "travako_job"))
    }
}
