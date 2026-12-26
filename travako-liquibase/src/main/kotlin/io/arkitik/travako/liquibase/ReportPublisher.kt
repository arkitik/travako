package io.arkitik.travako.liquibase

import liquibase.Scope
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.sql.SQLException

/** Writes the report to the Liquibase log (INFO summary, WARN per skip, state change and note) and to a file if set. */
internal class ReportPublisher(private val file: String?) {
    private val log = Scope.getCurrentScope().getLog(MigrateV3Jobs::class.java)

    fun publish(report: MigrationReport) {
        log.info("Travako v3 migration: ${report.summary()}")
        report.details().forEach { log.warning("Travako v3 migration: $it") }
        file?.let { Files.write(Path.of(it), report.render()) }
    }
}

/** The message that reaches Liquibase for a failure of the run. */
internal fun describeFailure(e: Exception): String = when (e) {
    is SQLException -> "the v3 job migration failed and can be run again: ${e.message}"
    is IOException -> "the migration report could not be written: ${e.message}"
    else -> e.message ?: e.javaClass.simpleName
}

/** Runs [run] and publishes its report, also when it fails part-way, so the committed batches are not lost. */
// A failure of any kind is rethrown after the report is published.
@Suppress("TooGenericExceptionCaught")
internal fun runAndPublish(run: MigrationRun, publisher: ReportPublisher) {
    val failure = try {
        run.run()
        null
    } catch (e: Exception) {
        run.report.interrupted(describeFailure(e))
        e
    }
    val published = runCatching { publisher.publish(run.report) }
    if (failure == null) {
        published.getOrThrow()
    } else {
        published.exceptionOrNull()?.let(failure::addSuppressed)
        throw failure
    }
}
