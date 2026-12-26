package io.arkitik.travako.liquibase

import java.sql.Types
import java.time.LocalDateTime

/** A v3 job and its params, as read from `travako_job_instance` and `travako_job_instance_param`. */
internal data class V3Job(
    val uuid: String,
    val cluster: String,
    val key: String,
    val className: String,
    val status: String,
    val trigger: String,
    val triggerType: String,
    val singleRun: Boolean,
    val lastRun: LocalDateTime?,
    val nextRun: LocalDateTime?,
    val created: LocalDateTime?,
    val params: Map<String, String?>,
)

/** A row of `travako_job` (data-model.md `V4Job`); the status columns that v3 has no source for hold their defaults. */
internal data class V4Job(
    val id: String,
    val cluster: String,
    val key: String,
    val handler: String,
    val scheduleType: String,
    val scheduleExpr: String,
    val scheduleZone: String?,
    val initialDelayMs: Long?,
    val status: String,
    val nextFireAt: Long?,
    val lastFireAt: Long?,
    val params: String,
    val createdAt: Long,
) {
    /** The column values in the order of [COLUMNS]. */
    fun values(): List<Any?> = listOf(
        id, cluster, key, handler, scheduleType, scheduleExpr,
        scheduleZone, initialDelayMs, status, 0.toShort(), nextFireAt, lastFireAt,
        null, null, 0L, 0, DEFAULT_MAX_ATTEMPTS, DEFAULT_BACKOFF_MS,
        null, "FIRE_NOW", params, null, createdAt, createdAt,
    )

    companion object {
        private const val DEFAULT_MAX_ATTEMPTS = 1
        private const val DEFAULT_BACKOFF_MS = 30_000L

        val COLUMNS: List<Pair<String, Int>> = listOf(
            "id" to Types.VARCHAR, "cluster_name" to Types.VARCHAR, "job_key" to Types.VARCHAR,
            "handler" to Types.VARCHAR, "schedule_type" to Types.VARCHAR, "schedule_expr" to Types.VARCHAR,
            "schedule_zone" to Types.VARCHAR, "initial_delay_ms" to Types.BIGINT, "status" to Types.VARCHAR,
            "pause_requested" to Types.SMALLINT, "next_fire_at" to Types.BIGINT, "last_fire_at" to Types.BIGINT,
            "owner" to Types.VARCHAR, "lease_until" to Types.BIGINT, "version" to Types.BIGINT,
            "attempt" to Types.INTEGER, "max_attempts" to Types.INTEGER, "backoff_ms" to Types.BIGINT,
            "timeout_ms" to Types.BIGINT, "misfire_policy" to Types.VARCHAR, "params" to Types.CLOB,
            "last_error" to Types.VARCHAR, "created_at" to Types.BIGINT, "updated_at" to Types.BIGINT,
        )
    }
}
