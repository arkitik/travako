package io.arkitik.travako.liquibase

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The layout that is read, and the columns that must exist. */
internal class V3LayoutCheckTest : CheckBase() {
    @Test
    fun `a job table with no server_uuid is refused as not a v3 table`() {
        Probe.execute(db.connection(), "CREATE TABLE travako_job_instance (uuid VARCHAR(255))")
        val message = refusal("Asia/Amman")
        assertTrue("no server_uuid column" in message, message)
    }

    @Test
    fun `the released layout passes`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), listOf(V3Row("a")))
        check("Asia/Amman")
    }

    @Test
    fun `the released layout without its server table is refused and names the table`() {
        V3Schema.create(db.connection(), "h2")
        Probe.execute(db.connection(), "DROP ALL OBJECTS")
        val ddl = "CREATE TABLE travako_job_instance (uuid VARCHAR(255), server_uuid VARCHAR(255))"
        Probe.execute(db.connection(), ddl)
        assertTrue("travako_server" in refusal("Asia/Amman"))
    }

    @Test
    fun `a job table that lacks another column is refused and names it`() {
        val ddl = "CREATE TABLE travako_job_instance (uuid VARCHAR(255), server_uuid VARCHAR(255))"
        Probe.execute(db.connection(), ddl)
        val message = refusal("Asia/Amman")
        assertTrue("travako_job_instance.job_key" in message, message)
    }

    @Test
    fun `the prefix selects the tables that are checked and a bad prefix is refused`() {
        V3Schema.create(db.connection(), "h2", "app_")
        V3Schema.insert(db.connection(), listOf(V3Row("a")), "app_")
        val other = refusal(null).lowercase()
        assertTrue("app_travako_job_instance" in other, "a v3 table under another prefix is not skipped")
        assertEquals(ZONE_REQUIRED, refusal(null, "app_"))
        assertTrue("travako.table-prefix" in refusal("Asia/Amman", "1;drop"))
    }
}
