package io.arkitik.travako.liquibase

import java.time.Instant
import java.time.ZoneId
import java.util.UUID

private const val MAX_CLUSTER = 100
private const val MAX_KEY = 190
private const val HANDLER_PREFIX = "class:"

/** A v3 status that changed on the way: reported as `STATE` (data-model.md state map). */
internal data class StateChange(val from: String, val to: String)

/** The outcome for one v3 job. */
internal sealed interface Converted {
    data class Ok(val job: V4Job, val change: StateChange?, val note: String?) : Converted

    data class Skipped(val cluster: String, val key: String, val reason: SkipReason, val field: String?) : Converted
}

/** The whole mapping of data-model.md for one job: identity, handler, schedule, state, due time and params. */
internal class JobConverter(zone: ZoneId, private val runStart: Instant) {
    private val schedules = ScheduleConverter(zone, runStart)
    private val times = LocalTimes(zone)

    fun convert(job: V3Job): Converted = try {
        build(job)
    } catch (skip: SkipJob) {
        Converted.Skipped(job.cluster, job.key, skip.reason, skip.field)
    }

    private fun build(job: V3Job): Converted.Ok {
        requireWithinLimits(job)
        val schedule = schedules.convert(job)
        val (status, next) = state(job)
        val note = ConversionNotes.of(job, schedule)
        return Converted.Ok(v4(job, schedule, status, next), change(job.status, status), note)
    }

    private fun v4(job: V3Job, schedule: V4Schedule, status: String, next: Long?) = V4Job(
        id = idOf(job.cluster, job.key),
        cluster = job.cluster,
        key = job.key,
        handler = HANDLER_PREFIX + ConversionNotes.handlerClass(job.className),
        scheduleType = schedule.type,
        scheduleExpr = schedule.expr,
        scheduleZone = schedule.zone,
        initialDelayMs = schedule.initialDelayMs,
        status = status,
        nextFireAt = next,
        lastFireAt = times.epochMillis(job.lastRun),
        params = ParamFolder.fold(job.params),
        createdAt = times.epochMillis(job.created) ?: runStart.toEpochMilli(),
    )

    private fun requireWithinLimits(job: V3Job) {
        val tooLong = when {
            job.cluster.length > MAX_CLUSTER -> SkipJob(SkipReason.CLUSTER_TOO_LONG, "server_key")
            job.key.length > MAX_KEY -> SkipJob(SkipReason.KEY_TOO_LONG, "job_key")
            HANDLER_PREFIX.length + ConversionNotes.handlerClass(job.className).length > MAX_KEY ->
                SkipJob(SkipReason.HANDLER_TOO_LONG, "job_class_name")
            else -> null
        }
        if (tooLong != null) throw tooLong
    }

    /** The v4 status and the due time (epoch ms) of a v3 job; "run start" when it has none or was running. */
    private fun state(job: V3Job): Pair<String, Long?> {
        val now = runStart.toEpochMilli()
        return when (job.status) {
            "WAITING", "DOWN" -> "WAITING" to (times.epochMillis(job.nextRun) ?: now)
            "RUNNING" -> "WAITING" to now
            "DONE" -> "DONE" to null
            else -> throw SkipJob(SkipReason.UNKNOWN_STATUS, "job_status")
        }
    }

    private fun change(from: String, to: String): StateChange? = if (from == to) null else StateChange(from, to)

    companion object {
        /** The deterministic id of a job: the same cluster and key give the same id on every run. */
        fun idOf(cluster: String, key: String): String =
            UUID.nameUUIDFromBytes("$cluster/$key".toByteArray(Charsets.UTF_8)).toString()
    }
}
