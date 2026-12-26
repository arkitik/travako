package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The parameters of contracts/migration.md. */
internal class MigrationSettingsTest {
    private fun assertRefused(parameter: String, prefix: String, zone: String, batch: String) {
        val failure = assertFailsWith<IllegalArgumentException> { MigrationSettings.parse(prefix, zone, batch, "") }
        assertTrue(parameter in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `blank parameters mean not given and the defaults apply`() {
        val settings = MigrationSettings.parse("", " ", "", "")
        assertEquals("", settings.prefix)
        assertNull(settings.zone)
        assertEquals(500, settings.batchSize)
        assertNull(settings.reportFile)
        assertEquals("travako_job", settings.tables.v4Jobs)
    }

    @Test
    fun `values are read and the prefix is applied to every table name`() {
        val settings = MigrationSettings.parse("app_", "Asia/Amman", "100", "/tmp/r.txt")
        assertEquals("Asia/Amman", settings.zone?.id)
        assertEquals(100, settings.batchSize)
        assertEquals("/tmp/r.txt", settings.reportFile)
        val tables = settings.tables
        assertEquals("app_travako_job_instance", tables.v3Jobs)
        assertEquals("app_travako_job_instance_param", tables.v3Params)
        assertEquals("app_travako_job", tables.v4Jobs)
        assertEquals("app_travako_server", tables.v3Servers)
    }

    @Test
    fun `the v3 tables are listed so that a table comes before the tables it points to`() {
        val all = TableNames("").v3All
        assertEquals(7, all.size)
        assertEquals("travako_server", all.last())
        assertTrue(all.indexOf("travako_job_event") < all.indexOf("travako_job_instance"))
        assertTrue(all.indexOf("travako_runner_job_event_state") < all.indexOf("travako_job_event"))
        assertTrue(all.indexOf("travako_job_instance") < all.indexOf("travako_scheduler_runner"))
        assertTrue(all.indexOf("travako_leader") < all.indexOf("travako_scheduler_runner"))
        assertEquals("app_travako_server", TableNames("app_").v3All.last())
    }

    @Test
    fun `an unknown zone, a bad prefix and a bad batch size are refused with a message that names the parameter`() {
        assertRefused("travako.zone", "", "Mars/Base", "")
        assertRefused("travako.table-prefix", "1;drop", "", "")
        listOf("0", "1001", "x").forEach { assertRefused("travako.batch-size", "", "", it) }
    }
}
