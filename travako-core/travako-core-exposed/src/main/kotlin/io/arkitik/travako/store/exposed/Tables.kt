package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.core.Column
import java.time.Instant

private const val KEY_LENGTH = 190
private const val CLUSTER_LENGTH = 100
private const val STATUS_LENGTH = 16
private const val ZONE_LENGTH = 64
private const val EXPR_LENGTH = 255
internal const val ERROR_LENGTH = 1000

/**
 * An instant column, stored as epoch milliseconds. A database timestamp is converted by the driver through the
 * default zone of the JVM or the session, which swaps the two instants that share one local time when daylight saving
 * ends (and shifts every value on some drivers). A number has no zone to get wrong, and sorts like a time.
 */
private fun Table.utc(name: String): Column<Instant> = long(name).transform(
    wrap = { Instant.ofEpochMilli(it) },
    unwrap = { it.toEpochMilli() },
)

private fun Table.utcOrNull(name: String): Column<Instant?> = long(name).nullable().transform(
    wrap = { it?.let(Instant::ofEpochMilli) },
    unwrap = { it?.toEpochMilli() },
)

/** `travako_job` (data-model.md `travako_job`), named with the configured prefix. */
internal class JobTable(prefix: String) : Table("${prefix}travako_job") {
    val id = varchar("id", UUID_LENGTH)
    val cluster = varchar("cluster_name", CLUSTER_LENGTH)
    val jobKey = varchar("job_key", KEY_LENGTH)
    val handler = varchar("handler", KEY_LENGTH)
    val scheduleType = varchar("schedule_type", STATUS_LENGTH)
    val scheduleExpr = varchar("schedule_expr", EXPR_LENGTH)
    val scheduleZone = varchar("schedule_zone", ZONE_LENGTH).nullable()
    val initialDelayMs = long("initial_delay_ms").nullable()
    val status = varchar("status", STATUS_LENGTH)
    val pauseRequested = short("pause_requested")
    val nextFireAt = utcOrNull("next_fire_at")
    val lastFireAt = utcOrNull("last_fire_at")
    val owner = varchar("owner", KEY_LENGTH).nullable()
    val leaseUntil = utcOrNull("lease_until")
    val version = long("version")
    val attempt = integer("attempt")
    val maxAttempts = integer("max_attempts")
    val backoffMs = long("backoff_ms")
    val timeoutMs = long("timeout_ms").nullable()
    val misfirePolicy = varchar("misfire_policy", STATUS_LENGTH)
    // Read while the transaction is open: with a CLOB column (H2, Oracle) the value is a locator that dies with the
    // connection, and the rows of a claim are mapped after the transaction (an unpooled data source closes it).
    val params = text("params", eagerLoading = true)
    val lastError = varchar("last_error", ERROR_LENGTH).nullable()
    val createdAt = utc("created_at")
    val updatedAt = utc("updated_at")

    override val primaryKey = PrimaryKey(id)

    init {
        uniqueIndex("${prefix}travako_job_key", cluster, jobKey)
        index("${prefix}travako_job_due", false, cluster, status, nextFireAt)
        index("${prefix}travako_job_lease", false, cluster, status, leaseUntil)
        index("${prefix}travako_job_owner", false, owner)
    }

    private companion object {
        const val UUID_LENGTH = 36
    }
}

/** `travako_runner` (data-model.md `travako_runner`), named with the configured prefix. */
internal class RunnerTable(prefix: String) : Table("${prefix}travako_runner") {
    val cluster = varchar("cluster_name", CLUSTER_LENGTH)
    val runnerId = varchar("runner_id", KEY_LENGTH)
    val host = varchar("host", EXPR_LENGTH)
    val state = varchar("runner_state", 8)
    val startedAt = utc("started_at")
    val lastHeartbeat = utc("last_heartbeat")
    val version = varchar("version", 32)

    override val primaryKey = PrimaryKey(cluster, runnerId)
}

/** Both tables of one store. */
internal class Tables(prefix: String) {
    val jobs = JobTable(prefix)
    val runners = RunnerTable(prefix)
}
