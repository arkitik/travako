package io.arkitik.travako.liquibase

import liquibase.exception.LiquibaseException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val ZONE_PARAMS = mapOf("travako.zone" to "Asia/Amman")

/** The message in lower case: H2 and Oracle report the table names they stored in upper case. */
private fun lower(failure: Throwable): String = messages(failure).lowercase()

private fun messages(failure: Throwable): String =
    generateSequence(failure) { it.cause }.joinToString { it.message.orEmpty() }

/** US2 and SC-006: the run is refused before it changes anything. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class RefusalContract(target: MigrationTarget) : MigrationBase(target) {
    @Test
    fun `without the zone the run halts, names the parameter, and nothing is created or changed`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a"), V3Row("b")))
        val failure = assertFailsWith<LiquibaseException> { db.update() }
        assertTrue("travako.zone" in messages(failure), messages(failure))
        val c = db.connection()
        assertFalse(Probe.exists(c, "travako_job"))
        assertFalse(Probe.exists(c, "travako_runner"))
        assertEquals(2L, Probe.count(c, "travako_job_instance"))
    }

    @Test
    fun `an unknown zone halts and changes nothing`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        assertFailsWith<LiquibaseException> { db.update(mapOf("travako.zone" to "Mars/Base")) }
        assertFalse(Probe.exists(db.connection(), "travako_job"))
    }

    @Test
    fun `a job table with neither server_uuid nor server_key halts with a message that says so`() {
        val db = database()
        Probe.execute(db.connection(), "CREATE TABLE travako_job_instance (uuid VARCHAR(255))")
        val failure = assertFailsWith<LiquibaseException> { db.update(ZONE_PARAMS) }
        assertTrue("neither a server_uuid nor a server_key" in messages(failure), messages(failure))
        assertFalse(Probe.exists(db.connection(), "travako_job"))
    }

    @Test
    fun `a prefix without the underscore halts, migrates nothing, records nothing, and the right prefix then works`() {
        val db = v3Database("app_")
        V3Schema.insert(db.connection(), listOf(V3Row("a")), "app_")
        val failure = assertFailsWith<LiquibaseException> {
            db.update(ZONE_PARAMS + ("travako.table-prefix" to "app"))
        }
        assertTrue("apptravako_job_instance" in lower(failure) && "'app_'" in lower(failure), messages(failure))
        assertFalse(Probe.exists(db.connection(), "apptravako_job"))
        db.update(ZONE_PARAMS + ("travako.table-prefix" to "app_"))
        assertEquals(1L, Probe.count(db.connection(), "app_travako_job"))
    }

    @Test
    fun `a zone with no v3 table halts unless the run says it is a new install`() {
        val db = database()
        val failure = assertFailsWith<LiquibaseException> { db.update(ZONE_PARAMS) }
        assertTrue("travako_job_instance" in messages(failure), messages(failure))
        assertFalse(Probe.exists(db.connection(), "travako_job"))
        db.update(ZONE_PARAMS + ("travako.new-install" to "true"))
        assertTrue(Probe.exists(db.connection(), "travako_job"))
    }

    @Test
    fun `a prefixed v3 database and a run without parameters halts and the run with the prefix then works`() {
        val db = v3Database("app_")
        V3Schema.insert(db.connection(), listOf(V3Row("a")), "app_")
        val failure = assertFailsWith<LiquibaseException> { db.update() }
        assertTrue("app_travako_job_instance" in lower(failure), messages(failure))
        assertFalse(Probe.exists(db.connection(), "travako_job"))
        db.update(ZONE_PARAMS + ("travako.table-prefix" to "app_"))
        assertEquals(1L, Probe.count(db.connection(), "app_travako_job"))
    }

    @Test
    fun `the new-install parameter does not skip a v3 database under another prefix, and the right run then works`() {
        val db = v3Database()
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        listOf("app_", "app").forEach { wrong ->
            val failure = assertFailsWith<LiquibaseException> {
                db.update(ZONE_PARAMS + ("travako.table-prefix" to wrong) + ("travako.new-install" to "true"))
            }
            assertTrue("travako_job_instance" in messages(failure), messages(failure))
        }
        assertFalse(Probe.exists(db.connection(), "app_travako_job"))
        db.update(ZONE_PARAMS + ("travako.new-install" to "true"))
        assertEquals(1L, Probe.count(db.connection(), "travako_job"))
    }
}
