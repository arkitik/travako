package io.arkitik.travako.liquibase

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** The reader on H2: batches by `uuid` after the previous batch, params of a batch loaded with the jobs. */
internal class V3JobReaderTest {
    private val db = H2Target.fresh()

    @AfterTest
    fun cleanUp() = db.close()

    private fun reader(prefix: String = "", batch: Int = 2, serverKey: Boolean = false): V3JobReader {
        V3Schema.create(db.connection(), "h2", prefix, serverKey)
        val layout = if (serverKey) V3Layout.SERVER_KEY else V3Layout.SERVER_TABLE
        return V3JobReader(db.connection(), MigrationSettings(prefix = prefix).tables, layout, batch)
    }

    @Test
    fun `an empty v3 table has no rows and no batch`() {
        val reader = reader()
        assertFalse(reader.hasRows())
        assertTrue(reader.batch(null).isEmpty())
    }

    @Test
    fun `jobs are read in batches after the uuid of the previous batch and end with an empty batch`() {
        val reader = reader()
        V3Schema.insert(db.connection(), (1..5).map { V3Row("job$it", params = mapOf("n" to "$it", "x" to "")) })
        assertTrue(reader.hasRows())
        val first = reader.batch(null)
        val second = reader.batch(first.last().uuid)
        val third = reader.batch(second.last().uuid)
        assertEquals(listOf(2, 2, 1), listOf(first.size, second.size, third.size))
        assertEquals(listOf("job1", "job2", "job3", "job4", "job5"), (first + second + third).map { it.key })
        assertTrue(reader.batch(third.last().uuid).isEmpty())
        assertEquals(mapOf("n" to "3", "x" to ""), second.first().params)
    }

    @Test
    fun `every column is read, NULL values stay null here and the prefix is applied`() {
        val reader = reader("app_")
        val row = V3Row(
            "k", cluster = "c", status = "DOWN", type = "DURATION", trigger = "500ms", params = mapOf("p" to null),
        )
        V3Schema.insert(db.connection(), listOf(row), "app_")
        val job = reader.batch(null).single()
        val read = listOf(job.cluster, job.key, job.status, job.triggerType, job.trigger)
        assertEquals(listOf("c", "k", "DOWN", "DURATION", "500ms"), read)
        assertEquals("com.acme.Job", job.className)
        assertEquals(row.next, job.nextRun)
        assertEquals(mapOf("p" to null), job.params)
    }

    @Test
    fun `the cluster comes from the server table of the released layout, one cluster per server key`() {
        val reader = reader()
        V3Schema.insert(db.connection(), listOf(V3Row("a", cluster = "billing"), V3Row("a", cluster = "main")))
        assertEquals(listOf("billing/a", "main/a"), reader.batch(null).map { "${it.cluster}/${it.key}" }.sorted())
    }

    @Test
    fun `a job table with its own server_key column is read without a join`() {
        val reader = reader("k_", serverKey = true)
        V3Schema.insert(db.connection(), listOf(V3Row("a", cluster = "billing", params = mapOf("p" to "1"))), "k_")
        val job = reader.batch(null).single()
        assertEquals("billing", job.cluster)
        assertEquals(mapOf("p" to "1"), job.params)
    }
}
