package io.arkitik.travako.liquibase

import java.time.DateTimeException
import java.time.ZoneId

private val PREFIX = Regex("([A-Za-z][A-Za-z0-9_]{0,30})?")
private const val MAX_BATCH = 1000
private const val DEFAULT_BATCH = 500

/**
 * The names of the v3 tables that are read and of the v4 table that is written, with the optional prefix. [prefix]
 * is used as it is: v3 itself puts an underscore between its prefix and the table name (the v3 setting `app` gives
 * `app_travako_job_instance`), so a v3 prefix `app` is given here as `app_`.
 */
internal class TableNames(val prefix: String) {
    val v3Jobs = "${prefix}travako_job_instance"
    val v3Params = "${prefix}travako_job_instance_param"
    val v3Servers = "${prefix}travako_server"
    val v4Jobs = "${prefix}travako_job"

    /** Every v3 table, each listed before the tables it points to, so this is the order to drop them in. */
    val v3All = listOf(
        "travako_runner_job_event_state", "travako_job_event", "travako_job_instance_param", "travako_leader",
        "travako_job_instance", "travako_scheduler_runner", "travako_server",
    ).map { "$prefix$it" }
}

/**
 * The parameters of the migration (contracts/migration.md). A blank [zone] means "not given"; it is refused only when
 * there are jobs to convert, so that a new install needs none.
 */
internal data class MigrationSettings(
    val prefix: String = "",
    val zone: ZoneId? = null,
    val batchSize: Int = DEFAULT_BATCH,
    val reportFile: String? = null,
) {
    init {
        require(PREFIX.matches(prefix)) {
            "travako.table-prefix '$prefix' is not allowed: use a letter followed by up to 30 letters, digits or '_'"
        }
        require(batchSize in 1..MAX_BATCH) { "travako.batch-size must be from 1 to $MAX_BATCH, not $batchSize" }
    }

    val tables: TableNames get() = TableNames(prefix)

    companion object {
        /** Builds the settings from the text parameters of the changelog; a blank value is "not given". */
        fun parse(prefix: String?, zone: String?, batchSize: String?, reportFile: String?): MigrationSettings =
            MigrationSettings(
                prefix = prefix.orEmpty().trim(),
                zone = parseZone(zone),
                batchSize = batchSize?.trim()?.takeIf { it.isNotEmpty() }?.let { parseBatch(it) } ?: DEFAULT_BATCH,
                reportFile = reportFile?.trim()?.takeIf { it.isNotEmpty() },
            )

        private fun parseBatch(text: String): Int =
            text.toIntOrNull() ?: throw IllegalArgumentException("travako.batch-size '$text' is not a number")

        /** Null for a blank value; an unknown zone id is an [IllegalArgumentException] naming the parameter. */
        fun parseZone(text: String?): ZoneId? {
            val value = text?.trim().orEmpty()
            if (value.isEmpty()) return null
            return try {
                ZoneId.of(value)
            } catch (e: DateTimeException) {
                throw IllegalArgumentException("travako.zone '$value' is not a zone id (for example Asia/Amman)", e)
            }
        }
    }
}
