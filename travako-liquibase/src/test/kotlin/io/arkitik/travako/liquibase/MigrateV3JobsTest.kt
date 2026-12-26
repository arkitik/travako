package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.CustomChangeException
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The custom change on H2, called as Liquibase calls it: parameters by setters, then `execute`. */
internal class MigrateV3JobsTest {
    private val db = H2Target.fresh()

    @AfterTest
    fun cleanUp() = db.close()

    private fun database(): Database =
        DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(db.connection()))

    private fun change(zone: String?, batch: String? = "2", report: String? = null) = MigrateV3Jobs().also {
        it.setTablePrefix("")
        it.setZone(zone)
        it.setBatchSize(batch)
        it.setReportFile(report)
    }

    @Test
    fun `valid parameters give no validation error and a bad one is named`() {
        assertFalse(change("Asia/Amman").validate(database()).hasErrors())
        assertTrue("travako.zone" in change("Mars/Base").validate(database()).errorMessages.joinToString())
        assertTrue("travako.batch-size" in change("Asia/Amman", "0").validate(database()).errorMessages.joinToString())
    }

    @Test
    fun `execute copies the jobs in batches and commits them`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), (1..5).map { V3Row("j$it", params = mapOf("p" to "$it")) })
        db.update(mapOf("travako.zone" to "Asia/Amman"))
        Probe.execute(db.connection(), "DELETE FROM travako_job")
        change("Asia/Amman").execute(database())
        assertEquals(5L, Probe.count(db.connection(), "travako_job"))
        assertEquals("""{"p":"3"}""", Probe.job(db.connection(), "main", "j3")["params"])
    }

    @Test
    fun `execute without a zone fails naming the parameter and writes nothing`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        db.update(mapOf("travako.zone" to "Asia/Amman"))
        Probe.execute(db.connection(), "DELETE FROM travako_job")
        val failure = assertFailsWith<CustomChangeException> { change(null).execute(database()) }
        assertTrue("travako.zone" in failure.message.orEmpty(), failure.message)
        assertEquals(0L, Probe.count(db.connection(), "travako_job"))
    }

    @Test
    fun `a database error is reported as a failure that says the run can be repeated`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        val failure = assertFailsWith<CustomChangeException> { change("Asia/Amman").execute(database()) }
        assertTrue("can be run again" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `the confirmation message names the migration`() {
        assertTrue("migrated" in change(null).confirmationMessage)
    }
}
