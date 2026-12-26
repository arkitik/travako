package io.arkitik.travako.liquibase

import java.sql.Connection
import java.time.Instant

/** The message of a run that was refused before it changed anything. */
internal const val ZONE_REQUIRED = "travako.zone is required: the v3 job table has jobs, and their cron expressions " +
    "and local times need the zone of the v3 JVM (for example Asia/Amman); set it and run again"

/**
 * One migration run on [connection]: reads the v3 jobs in batches, converts each and writes the new ones, one commit
 * per batch. Re-running is safe: a job that already has a v4 row is skipped and reported, never overwritten (R4).
 */
internal class MigrationRun(
    private val connection: Connection,
    private val settings: MigrationSettings,
    private val runStart: Instant,
) {
    private val tables = settings.tables
    /** What has been done so far; complete after [run], and the committed part of it after a failure. */
    val report = MigrationReport()

    fun run(): MigrationReport {
        val layout = checkNotNull(V3Layout.detect(connection, tables.v3Jobs)) {
            "${tables.v3Jobs} has neither a server_key nor a server_uuid column: it is not a Travako v3 job table"
        }
        val reader = V3JobReader(connection, tables, layout, settings.batchSize)
        if (!reader.hasRows()) return report
        val zone = checkNotNull(settings.zone) { ZONE_REQUIRED }
        val previous = connection.autoCommit
        connection.autoCommit = false
        try {
            copyAll(reader, JobConverter(zone, runStart), V4JobWriter(connection, tables.v4Jobs))
        } finally {
            // Ends the read transaction that is left open after the last batch (and undoes a failed one), so that no
            // lock on the v3 tables outlives the run; then the connection goes back to how it was.
            connection.rollback()
            connection.autoCommit = previous
        }
        return report
    }

    private fun copyAll(reader: V3JobReader, converter: JobConverter, writer: V4JobWriter) {
        var after: String? = null
        do {
            val jobs = reader.batch(after)
            if (jobs.isNotEmpty()) migrate(jobs.map(converter::convert), writer)
            after = jobs.lastOrNull()?.uuid
        } while (jobs.size == settings.batchSize)
    }

    /** One batch: all of it is committed together, or none of it (a failure rolls back and is rethrown). */
    private fun migrate(converted: List<Converted>, writer: V4JobWriter) {
        val ok = converted.filterIsInstance<Converted.Ok>()
        val (present, freshCount) = commitBatch(ok, writer)
        record(converted, freshCount, present)
    }

    // Any failure is rethrown unchanged after the rollback, so the batch is never left half done in the transaction.
    @Suppress("TooGenericExceptionCaught")
    private fun commitBatch(ok: List<Converted.Ok>, writer: V4JobWriter): Pair<Set<Pair<String, String>>, Int> =
        try {
            val present = writer.existing(ok.map { it.job.cluster to it.job.key })
            val fresh = ok.filter { (it.job.cluster to it.job.key) !in present }
            writer.insert(fresh.map { it.job })
            connection.commit()
            present to fresh.size
        } catch (failure: Exception) {
            connection.rollback()
            throw failure
        }

    private fun record(converted: List<Converted>, freshCount: Int, present: Set<Pair<String, String>>) {
        report.migrated(freshCount)
        converted.forEach { item ->
            when (item) {
                is Converted.Skipped -> report.skipped(item.cluster, item.key, item.reason, item.field)
                is Converted.Ok -> recordOk(item, present)
            }
        }
    }

    private fun recordOk(item: Converted.Ok, present: Set<Pair<String, String>>) {
        val job = item.job
        if ((job.cluster to job.key) in present) {
            report.skipped(job.cluster, job.key, SkipReason.ALREADY_PRESENT, null)
            return
        }
        item.change?.let { report.stateChanged(job.cluster, job.key, it) }
        item.note?.let { report.warning(job.cluster, job.key, it) }
    }
}
