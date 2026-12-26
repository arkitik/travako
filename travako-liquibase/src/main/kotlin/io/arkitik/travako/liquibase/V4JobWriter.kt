package io.arkitik.travako.liquibase

import java.sql.Connection
import java.sql.PreparedStatement

/** Writes `travako_job` rows; never updates or deletes one, so a job that already exists is left as it is. */
internal class V4JobWriter(private val connection: Connection, private val table: String) {
    /** The `(cluster, key)` pairs among [wanted] that already have a row. */
    fun existing(wanted: List<Pair<String, String>>): Set<Pair<String, String>> =
        wanted.groupBy({ it.first }, { it.second }).flatMap { (cluster, keys) ->
            keysOf(cluster, keys).map { cluster to it }
        }.toSet()

    private fun keysOf(cluster: String, keys: List<String>): List<String> {
        val marks = keys.joinToString(",") { "?" }
        val sql = "SELECT job_key FROM $table WHERE cluster_name = ? AND job_key IN ($marks)"
        return connection.prepareStatement(sql).use { ps ->
            ps.setString(1, cluster)
            keys.forEachIndexed { i, key -> ps.setString(i + 2, key) }
            ps.executeQuery().use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toList() }
        }
    }

    fun insert(jobs: List<V4Job>) {
        if (jobs.isEmpty()) return
        val names = V4Job.COLUMNS.joinToString(", ") { it.first }
        val marks = V4Job.COLUMNS.joinToString(", ") { "?" }
        connection.prepareStatement("INSERT INTO $table ($names) VALUES ($marks)").use { ps ->
            jobs.forEach { job ->
                bind(ps, job.values())
                ps.addBatch()
            }
            ps.executeBatch()
        }
    }

    private fun bind(ps: PreparedStatement, values: List<Any?>) {
        values.forEachIndexed { i, value ->
            if (value == null) ps.setNull(i + 1, V4Job.COLUMNS[i].second) else ps.setObject(i + 1, value)
        }
    }
}
