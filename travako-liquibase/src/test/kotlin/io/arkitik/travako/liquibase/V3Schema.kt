package io.arkitik.travako.liquibase

import java.sql.Connection
import java.time.LocalDateTime

/** One v3 job row to insert; [index] makes the `uuid` so that batches are predictable. */
internal data class V3Row(
    val key: String,
    val cluster: String = "main",
    val className: String = "com.acme.Job",
    val status: String = "WAITING",
    val type: String = "CRON",
    val trigger: String = "0 0 * * * *",
    val single: Boolean = false,
    val last: LocalDateTime? = null,
    val next: LocalDateTime? = LocalDateTime.of(2026, 12, 25, 12, 0),
    val params: Map<String, String?> = emptyMap(),
)

private const val UUID_DIGITS = 6

/** The v3 tables created in the types of each database (see [V3Ddl]) and rows inserted into them. */
internal object V3Schema {
    private val CREATED = LocalDateTime.of(2026, 1, 1, 0, 0)

    /** Creates the seven released v3 tables. */
    fun create(c: Connection, dialect: String, prefix: String = "") {
        V3Ddl(dialect, prefix).released().forEach { sql -> c.createStatement().use { it.execute(sql) } }
        c.commit()
    }

    /** Inserts [rows]; the uuid of row i is `first + i` padded with zeros to six digits. Returns how many. */
    fun insert(c: Connection, rows: List<V3Row>, prefix: String = "", first: Int = 0): Int {
        ensureServers(c, prefix, rows.map { it.cluster }.toSet())
        val oracle = c.metaData.databaseProductName.contains("Oracle")
        val jobs = rows.mapIndexed { i, r -> (first + i).toString().padStart(UUID_DIGITS, '0') to r }
        insertJobs(c, prefix, jobs, oracle)
        c.commit()
        return rows.size
    }

    private fun insertJobs(c: Connection, prefix: String, jobs: List<Pair<String, V3Row>>, oracle: Boolean) {
        val job = "INSERT INTO ${prefix}travako_job_instance (uuid, creation_date, job_key, job_class_name, " +
            "job_status, server_uuid, job_trigger, job_trigger_type, last_running_time, next_execution_time, " +
            "single_run) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)"
        val param = "INSERT INTO ${prefix}travako_job_instance_param (uuid, creation_date, job_uuid, field_key, " +
            "field_value) VALUES (?, ?, ?, ?, ?)"
        c.prepareStatement(job).use { ps ->
            jobs.forEach { (uuid, r) -> bindJob(ps, uuid, r, oracle) }
            ps.executeBatch()
        }
        c.prepareStatement(param).use { ps ->
            jobs.forEach { (uuid, r) -> r.params.forEach { (k, v) -> bindParam(ps, uuid, k, v) } }
            ps.executeBatch()
        }
    }

    /** The `travako_server` row of each cluster: `srv-<cluster>`, created once. */
    private fun ensureServers(c: Connection, prefix: String, clusters: Set<String>) {
        val known = c.createStatement().use { st ->
            st.executeQuery("SELECT server_key FROM ${prefix}travako_server").use { rs ->
                generateSequence { if (rs.next()) rs.getString(1) else null }.toSet()
            }
        }
        c.prepareStatement("INSERT INTO ${prefix}travako_server (uuid, creation_date, server_key) VALUES (?, ?, ?)")
            .use { ps ->
                (clusters - known).forEach {
                    ps.setString(1, "srv-$it")
                    ps.setObject(2, CREATED)
                    ps.setString(3, it)
                    ps.addBatch()
                }
                ps.executeBatch()
            }
    }

    private fun bindJob(ps: java.sql.PreparedStatement, uuid: String, r: V3Row, oracle: Boolean) {
        ps.setString(1, uuid)
        ps.setObject(2, CREATED)
        ps.setString(3, r.key)
        ps.setString(4, r.className)
        ps.setString(5, r.status)
        ps.setString(6, "srv-${r.cluster}")
        ps.setString(7, r.trigger)
        ps.setString(8, r.type)
        ps.setObject(9, r.last)
        ps.setObject(10, r.next)
        if (oracle) ps.setString(11, if (r.single) "1" else "0") else ps.setBoolean(11, r.single)
        ps.addBatch()
    }

    private fun bindParam(ps: java.sql.PreparedStatement, uuid: String, key: String, value: String?) {
        ps.setString(1, "$uuid-$key")
        ps.setObject(2, CREATED)
        ps.setString(3, uuid)
        ps.setString(4, key)
        ps.setString(5, value)
        ps.addBatch()
    }
}
