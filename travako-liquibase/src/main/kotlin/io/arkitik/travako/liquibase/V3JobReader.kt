package io.arkitik.travako.liquibase

import java.sql.Connection
import java.sql.ResultSet
import java.time.LocalDateTime

private const val JOB_COLUMNS = "j.uuid, j.job_key, j.job_class_name, j.job_status, j.job_trigger, " +
    "j.job_trigger_type, j.single_run, j.last_running_time, j.next_execution_time, j.creation_date"
private val TRUE_TEXT = setOf("1", "y", "t", "true", "yes")

/**
 * Reads the v3 jobs in batches ordered by `uuid`, with the params of a batch in one query (no query per job). A
 * batch is the next [batchSize] rows after the `uuid` of the previous batch, which is portable (JDBC `maxRows`).
 */
internal class V3JobReader(
    private val connection: Connection,
    private val tables: TableNames,
    private val layout: V3Layout,
    private val batchSize: Int,
) {
    fun hasRows(): Boolean = connection.createStatement().use { st ->
        st.executeQuery("SELECT COUNT(*) FROM ${tables.v3Jobs}").use { it.next() && it.getLong(1) > 0 }
    }

    /** The next batch after the job with `uuid` [after] (the first batch when null); empty at the end. */
    fun batch(after: String?): List<V3Job> {
        val rows = jobRows(after)
        val params = paramsOf(rows.map { it.first })
        return rows.map { (uuid, job) -> job.copy(params = params[uuid].orEmpty()) }
    }

    private fun jobRows(after: String?): List<Pair<String, V3Job>> {
        val where = if (after == null) "" else " WHERE j.uuid > ?"
        val sql = "SELECT $JOB_COLUMNS, $cluster AS cluster_key FROM $source$where ORDER BY j.uuid"
        return connection.prepareStatement(sql).use { ps ->
            ps.maxRows = batchSize
            if (after != null) ps.setString(1, after)
            ps.executeQuery().use { rs -> generateSequence { if (rs.next()) readJob(rs) else null }.toList() }
        }
    }

    /** The cluster key: a column of the job table, or of the server table that the job points to. */
    private val cluster: String get() = if (layout == V3Layout.SERVER_KEY) "j.server_key" else "s.server_key"

    private val source: String
        get() = if (layout == V3Layout.SERVER_KEY) {
            "${tables.v3Jobs} j"
        } else {
            "${tables.v3Jobs} j JOIN ${tables.v3Servers} s ON s.uuid = j.server_uuid"
        }

    /** A flag column: BOOLEAN, a number, or the text of a CHAR(1) as Oracle stores it. */
    private fun flag(rs: ResultSet, column: String): Boolean = when (val raw = rs.getObject(column)) {
        null -> false
        is Boolean -> raw
        is Number -> raw.toInt() != 0
        else -> raw.toString().trim().lowercase() in TRUE_TEXT
    }

    private fun readJob(rs: ResultSet): Pair<String, V3Job> {
        val uuid = rs.getString("uuid")
        return uuid to V3Job(
            uuid = uuid,
            cluster = rs.getString("cluster_key"),
            key = rs.getString("job_key"),
            className = rs.getString("job_class_name"),
            status = rs.getString("job_status"),
            trigger = rs.getString("job_trigger"),
            triggerType = rs.getString("job_trigger_type"),
            singleRun = flag(rs, "single_run"),
            lastRun = rs.getObject("last_running_time", LocalDateTime::class.java),
            nextRun = rs.getObject("next_execution_time", LocalDateTime::class.java),
            created = rs.getObject("creation_date", LocalDateTime::class.java),
            params = emptyMap(),
        )
    }

    private fun paramsOf(uuids: List<String>): Map<String, Map<String, String?>> {
        if (uuids.isEmpty()) return emptyMap()
        val marks = uuids.joinToString(",") { "?" }
        val sql = "SELECT job_uuid, field_key, field_value FROM ${tables.v3Params} WHERE job_uuid IN ($marks)"
        val found = mutableMapOf<String, MutableMap<String, String?>>()
        connection.prepareStatement(sql).use { ps ->
            uuids.forEachIndexed { i, uuid -> ps.setString(i + 1, uuid) }
            ps.executeQuery().use { rs ->
                while (rs.next()) {
                    found.getOrPut(rs.getString("job_uuid")) { linkedMapOf() }[rs.getString("field_key")] =
                        rs.getString("field_value")
                }
            }
        }
        return found
    }
}
