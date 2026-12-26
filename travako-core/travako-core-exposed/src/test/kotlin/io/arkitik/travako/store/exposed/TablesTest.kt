package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals

internal class TablesTest {
    @Test
    fun `the tables carry the prefix`() {
        val tables = Tables("app_")
        assertEquals("app_travako_job", tables.jobs.tableName)
        assertEquals("app_travako_runner", tables.runners.tableName)
    }

    @Test
    fun `without a prefix the names are plain`() {
        assertEquals("travako_job", Tables("").jobs.tableName)
    }

    @Test
    fun `a job is unique per cluster and key and indexed for the claim and the lease queries`() {
        val names = Tables("p").jobs.indices.map { it.indexName }
        val expected = setOf("ptravako_job_key", "ptravako_job_due", "ptravako_job_lease", "ptravako_job_owner")
        assertEquals(expected, names.toSet())
    }
}
