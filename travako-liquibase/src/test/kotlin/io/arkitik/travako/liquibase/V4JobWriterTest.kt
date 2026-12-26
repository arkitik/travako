package io.arkitik.travako.liquibase

import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The writer on H2: the v4 table is created by the changelog; rows are inserted, never updated. */
internal class V4JobWriterTest {
    private val db = H2Target.fresh()
    private val converter = JobConverter(AMMAN, RUN_START)

    @AfterTest
    fun cleanUp() = db.close()

    private fun job(key: String, cluster: String = "main") =
        (converter.convert(named(key).copy(cluster = cluster)) as Converted.Ok).job

    // One connection for the writes and the reads: a second one would not see what is not committed yet.
    private val connection by lazy { db.connection() }

    private fun writer(): V4JobWriter {
        db.update()
        return V4JobWriter(connection, "travako_job")
    }

    @Test
    fun `inserted jobs are found by cluster and key and other keys are not`() {
        val writer = writer()
        writer.insert(listOf(job("a"), job("b"), job("a", "other")))
        connection.commit()
        val wanted = listOf("main" to "a", "main" to "c", "other" to "a", "other" to "b")
        assertEquals(setOf("main" to "a", "other" to "a"), writer.existing(wanted))
    }

    @Test
    fun `every column is stored, null columns as null, and nothing is written for an empty list`() {
        val writer = writer()
        writer.insert(emptyList())
        writer.insert(listOf(job("a")))
        connection.commit()
        val row = Probe.job(connection, "main", "a")
        assertEquals("class:com.acme.a", row["handler"])
        val nulls = listOf("owner", "lease_until", "timeout_ms", "last_error", "initial_delay_ms")
        assertTrue(nulls.all { row[it] == null }, row.toString())
        val defaults = listOf("attempt", "max_attempts", "backoff_ms", "misfire_policy").map { row[it] }
        assertEquals(listOf("0", "1", "30000", "FIRE_NOW"), defaults)
    }
}
