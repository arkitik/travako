package io.arkitik.travako.liquibase

import java.time.Duration
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime

private val MILLIS = Regex("(\\d+)ms")

/** A v4 schedule: the columns `schedule_type`, `schedule_expr`, `schedule_zone` and `initial_delay_ms`. */
internal data class V4Schedule(val type: String, val expr: String, val zone: String?, val initialDelayMs: Long?)

/**
 * Local times of the v3 JVM to instants: a time in a daylight-saving gap moves forward by the gap, a time in an
 * overlap takes the earlier offset (`ZonedDateTime.ofLocal` default), so every value is defined (data-model.md).
 */
internal class LocalTimes(private val zone: ZoneId) {
    fun instant(local: LocalDateTime): Instant = ZonedDateTime.ofLocal(local, zone, null).toInstant()

    fun epochMillis(local: LocalDateTime?): Long? = local?.let { instant(it).toEpochMilli() }
}

/** v3 trigger to v4 schedule (data-model.md `V4Job.schedule_type`, `V4Job.schedule_expr`, `V4Job.schedule_zone`). */
internal class ScheduleConverter(private val zone: ZoneId, private val runStart: Instant) {
    private val times = LocalTimes(zone)

    /** Throws [SkipJob] for a trigger type or interval that has no v4 counterpart. */
    fun convert(job: V3Job): V4Schedule = when {
        job.singleRun -> once(job)
        job.triggerType == "CRON" -> V4Schedule("CRON", CronRewrite.weekdayDays(job.trigger), zone.id, null)
        job.triggerType == "DURATION" -> V4Schedule("FIXED_DELAY", isoPeriod(job.trigger), null, 0L)
        else -> throw SkipJob(SkipReason.UNKNOWN_TRIGGER)
    }

    private fun once(job: V3Job): V4Schedule {
        val at = job.nextRun?.let(times::instant) ?: runStart
        return V4Schedule("ONCE", at.toString(), null, null)
    }

    private fun isoPeriod(stored: String): String {
        val millis = MILLIS.matchEntire(stored.trim())?.groupValues?.get(1)?.toLongOrNull()
        if (millis == null || millis <= 0) throw SkipJob(SkipReason.BAD_INTERVAL, "job_trigger")
        return Duration.ofMillis(millis).toString()
    }
}
