package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private val ZONE_PARAMS = mapOf("travako.zone" to "Asia/Amman")
private val UNUSED_INDEXES = listOf("travako_job_lease", "travako_job_owner")

/** US3: a new install, and the table prefix. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class InstallContract(target: MigrationTarget) : MigrationBase(target) {
    @Test
    fun `a new install gets the v4 tables and indexes, needs no zone, and a second run changes nothing`() {
        val db = database()
        db.update()
        db.update()
        val c = db.connection()
        assertTrue(Probe.exists(c, "travako_job") && Probe.exists(c, "travako_runner"))
        assertEquals(0, Probe.count(c, "travako_job"))
        val indexes = Probe.indexes(c, "travako_job")
        listOf("travako_job_key", "travako_job_due").forEach {
            assertTrue(it in indexes, "index $it missing: $indexes")
        }
        UNUSED_INDEXES.forEach { assertFalse(it in indexes, "index $it should not exist: $indexes") }
        assertFalse(Probe.exists(c, "travako_job_instance"))
    }

    @Test
    fun `an install of an earlier v4 build loses the two unused indexes`() {
        val db = database()
        db.update()
        val before = db.connection()
        before.createStatement().use {
            it.execute("CREATE INDEX travako_job_lease ON travako_job (cluster_name, status, lease_until)")
            it.execute("CREATE INDEX travako_job_owner ON travako_job (owner)")
            it.execute("DELETE FROM DATABASECHANGELOG WHERE ID LIKE 'v4.0.0-drop-travako_job_%'")
        }
        if (!before.autoCommit) before.commit()
        db.update()
        val indexes = Probe.indexes(db.connection(), "travako_job")
        UNUSED_INDEXES.forEach { assertFalse(it in indexes, "index $it was not dropped: $indexes") }
        assertTrue("travako_job_due" in indexes, "index travako_job_due missing: $indexes")
    }

    @Test
    fun `an empty v3 database needs no zone`() {
        val db = v3Database()
        db.update()
        assertTrue(Probe.exists(db.connection(), "travako_job"))
    }

    @Test
    fun `a new install with a prefix and the new-install parameter gets the prefixed tables`() {
        val db = database()
        db.update(mapOf("travako.table-prefix" to "app_", "travako.new-install" to "true"))
        assertTrue(Probe.exists(db.connection(), "app_travako_job"))
    }

    @Test
    fun `a table prefix is applied to the v3 tables that are read and the v4 tables that are written`() {
        val db = v3Database("app_")
        V3Schema.insert(db.connection(), listOf(V3Row("a", params = mapOf("p" to "1"))), "app_")
        db.update(ZONE_PARAMS + ("travako.table-prefix" to "app_"))
        val c = db.connection()
        assertEquals("""{"p":"1"}""", Probe.job(c, "main", "a", "app_")["params"])
        assertFalse(Probe.exists(c, "travako_job"))
        assertTrue("app_travako_job_key" in Probe.indexes(c, "app_travako_job"))
    }
}
