package io.arkitik.travako.liquibase

import java.lang.reflect.Proxy
import java.nio.file.Files
import java.sql.Connection
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The report file is the rendered report; without a file only the log is written. */
internal class ReportPublisherTest {
    private fun report() = MigrationReport().also {
        it.migrated(1)
        it.skipped("c", "k", SkipReason.UNKNOWN_STATUS, "job_status")
    }

    @Test
    fun `the file holds the rendered report in UTF-8`() {
        val file = Files.createTempFile("travako-report", ".txt")
        ReportPublisher(file.toString()).publish(report())
        assertEquals(report().render(), Files.readAllLines(file))
        Files.delete(file)
    }

    @Test
    fun `without a file nothing is written and publishing does not fail`() {
        ReportPublisher(null).publish(report())
    }

    /** A connection that fails on first use, as a database that went away does. */
    private fun brokenConnection(): Connection = Proxy.newProxyInstance(
        javaClass.classLoader, arrayOf(Connection::class.java),
    ) { _, _, _ -> throw SQLException("down") } as Connection

    @Test
    fun `a failed run is published too, with the partial line, and the failure is rethrown`() {
        val file = Files.createTempFile("travako-report", ".txt")
        val run = MigrationRun(brokenConnection(), MigrationSettings(), RUN_START)
        assertFailsWith<SQLException> { runAndPublish(run, ReportPublisher(file.toString())) }
        val lines = Files.readAllLines(file)
        Files.delete(file)
        val reason = "the%20v3%20job%20migration%20failed%20and%20can%20be%20run%20again%3A%20down"
        assertEquals("PARTIAL reason=$reason", lines[2])
    }
}
