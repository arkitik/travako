package io.arkitik.travako.liquibase

import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId

internal val AMMAN: ZoneId = ZoneId.of("Asia/Amman")
internal val RUN_START: Instant = Instant.parse("2026-12-25T10:00:00Z")

/** A v3 job with the defaults of a waiting cron job; tests change what they look at with `copy`. */
internal val BASE_JOB = V3Job(
    uuid = "u-job", cluster = "main", key = "job", className = "com.acme.job", status = "WAITING",
    trigger = "0 0 * * * *", triggerType = "CRON", singleRun = false, lastRun = null,
    nextRun = LocalDateTime.of(2026, 12, 25, 12, 0), created = LocalDateTime.of(2026, 1, 1, 0, 0), params = emptyMap(),
)

/** The base job under another key; its class is `com.acme.<key>`, as the handler of the converted job shows. */
internal fun named(key: String): V3Job = BASE_JOB.copy(uuid = "u-$key", key = key, className = "com.acme.$key")
