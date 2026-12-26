package io.arkitik.travako.liquibase

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The layout is told from the columns of the job table, whatever case the database stores them in. */
internal class V3LayoutTest {
    private val db = H2Target.fresh()

    @AfterTest
    fun cleanUp() = db.close()

    @Test
    fun `the released layout has server_uuid and the other has server_key`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.create(db.connection(), "h2", "k_", serverKey = true)
        assertEquals(V3Layout.SERVER_TABLE, V3Layout.detect(db.connection(), "travako_job_instance"))
        assertEquals(V3Layout.SERVER_KEY, V3Layout.detect(db.connection(), "k_travako_job_instance"))
    }

    @Test
    fun `a table with neither column is no layout`() {
        Probe.execute(db.connection(), "CREATE TABLE travako_job_instance (uuid VARCHAR(255))")
        assertNull(V3Layout.detect(db.connection(), "travako_job_instance"))
    }

    @Test
    fun `server_key wins when both columns exist, and the test on column names is by lower case`() {
        assertEquals(V3Layout.SERVER_KEY, V3Layout.of { it == "server_key" || it == "server_uuid" })
        assertEquals(V3Layout.SERVER_TABLE, V3Layout.of { it == "server_uuid" })
        assertNull(V3Layout.of { false })
    }
}
