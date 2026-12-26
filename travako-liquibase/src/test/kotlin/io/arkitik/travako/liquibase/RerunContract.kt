package io.arkitik.travako.liquibase

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

private val ZONE_PARAMS = mapOf("travako.zone" to "Asia/Amman")
private val V3_TABLES = listOf(
    "travako_runner_job_event_state", "travako_job_event", "travako_job_instance_param", "travako_leader",
    "travako_job_instance", "travako_scheduler_runner", "travako_server",
)

/** US2, FR-007 and FR-008: re-running, a failure half way, and the clean-up. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RerunContract(target: MigrationTarget) : MigrationBase(target) {
    @Test
    fun `running the migration again leaves the database identical and reports every job as already present`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf("a", "b", "c").map { V3Row(it, params = mapOf("p" to it)) })
        db.update(ZONE_PARAMS)
        val first = Probe.jobs(db.connection())
        Probe.execute(db.connection(), "DELETE FROM DATABASECHANGELOG WHERE id = 'v4.0.0-migrate-v3-jobs'")
        db.update(ZONE_PARAMS)
        assertEquals(first, Probe.jobs(db.connection()))
        val report = MigrationRun(db.connection(), MigrationSettings(zone = AMMAN), RUN_START).run()
        assertEquals(0, report.migratedCount)
        assertEquals(first.size, report.skippedCount)
        assertEquals(first, Probe.jobs(db.connection()))
    }

    @Test
    fun `a failure in the second batch keeps the first batch and a re-run completes without duplicates`() {
        val db = v3Database()
        db.update()
        V3Schema.insert(db.connection(), listOf("a", "b", "c", "poison", "e").map { V3Row(it) })
        val check = "ALTER TABLE travako_job ADD CONSTRAINT travako_poison CHECK (job_key <> 'poison')"
        Probe.execute(db.connection(), check)
        val settings = MigrationSettings(zone = AMMAN, batchSize = 2)
        val file = Files.createTempFile("travako-partial", ".txt")
        val run = MigrationRun(db.connection(), settings, RUN_START)
        assertFailsWith<java.sql.SQLException> { runAndPublish(run, ReportPublisher(file.toString())) }
        val lines = Files.readAllLines(file)
        Files.delete(file)
        assertTrue(lines[1].startsWith("found=2 migrated=2"), lines.toString())
        assertTrue(lines.any { it.startsWith("PARTIAL reason=") }, "the report of a failed run says it is partial")
        assertEquals(listOf("a", "b"), Probe.jobs(db.connection()).map { it["job_key"] })
        val drop = if (dialect == "mysql") "DROP CHECK" else "DROP CONSTRAINT"
        Probe.execute(db.connection(), "ALTER TABLE travako_job $drop travako_poison")
        assertEquals(3, MigrationRun(db.connection(), settings, RUN_START).run().migratedCount)
        assertEquals(listOf("a", "b", "c", "e", "poison"), Probe.jobs(db.connection()).map { it["job_key"] })
    }

    @Test
    fun `the v3 tables stay as they are, and the clean-up parameter removes them after the migration`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS)
        val c = db.connection()
        assertTrue(V3_TABLES.all { Probe.exists(c, it) }, "the v3 tables must stay without the clean-up")
        assertEquals(1L, Probe.count(c, "travako_job_instance"))
        db.update(ZONE_PARAMS + ("travako.drop-v3" to "true"))
        assertTrue(V3_TABLES.none { Probe.exists(c, it) }, "the clean-up must remove every v3 table")
        assertEquals(1L, Probe.count(c, "travako_job"))
    }

    @Test
    fun `a later clean-up stops before dropping anything, keeps the foreign key, and works once it is gone`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS)
        val ddl = "CREATE TABLE my_job_note (id VARCHAR(255) PRIMARY KEY, job_uuid VARCHAR(255), " +
            "CONSTRAINT my_job_note_fk FOREIGN KEY (job_uuid) REFERENCES travako_job_instance (uuid))"
        Probe.execute(db.connection(), ddl)
        val failure = assertFailsWith<liquibase.exception.LiquibaseException> {
            db.update(ZONE_PARAMS + ("travako.drop-v3" to "true"))
        }
        val messages = generateSequence<Throwable>(failure) { it.cause }.joinToString { it.message.orEmpty() }
        assertTrue("my_job_note" in messages.lowercase(), messages)
        assertTrue(V3_TABLES.all { Probe.exists(db.connection(), it) }, "nothing may be dropped")
        assertEquals(1, Probe.foreignKeys(db.connection(), "my_job_note"), "the foreign key of the operator stays")
        val drop = if (dialect == "mysql") "DROP FOREIGN KEY" else "DROP CONSTRAINT"
        Probe.execute(db.connection(), "ALTER TABLE my_job_note $drop my_job_note_fk")
        db.update(ZONE_PARAMS + ("travako.drop-v3" to "true"))
        assertTrue(V3_TABLES.none { Probe.exists(db.connection(), it) }, "the clean-up works once the key is gone")
    }

    @Test
    fun `a clean-up parameter that is not exactly true stops the run instead of silently dropping nothing`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS)
        listOf("TRUE", "True", " true").forEach { written ->
            val failure = assertFailsWith<liquibase.exception.LiquibaseException>(written) {
                db.update(ZONE_PARAMS + ("travako.drop-v3" to written))
            }
            val messages = generateSequence<Throwable>(failure) { it.cause }.joinToString { it.message.orEmpty() }
            assertTrue("exactly 'true'" in messages, messages)
            assertTrue(V3_TABLES.all { Probe.exists(db.connection(), it) }, "nothing may be dropped")
        }
        db.update(ZONE_PARAMS + ("travako.drop-v3" to "true"))
        assertTrue(V3_TABLES.none { Probe.exists(db.connection(), it) })
    }

    @Test
    fun `the migrate and the clean-up in one run work when no other table references a v3 table`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(ZONE_PARAMS + ("travako.drop-v3" to "true"))
        assertTrue(V3_TABLES.none { Probe.exists(db.connection(), it) })
        assertEquals(1L, Probe.count(db.connection(), "travako_job"))
    }
}
