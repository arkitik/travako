package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.concurrent.ConcurrentHashMap

private const val SEARCH_YEARS = 8L

/**
 * The first cron match strictly after an instant, in the schedule's zone. A local time inside a daylight-saving gap
 * fires at the first valid time after the gap; a local time that occurs twice fires once, at its first occurrence.
 */
internal class CronNextFire(private val parser: CronParser = CronParser()) {
    private val parsed = ConcurrentHashMap<String, CronExpression>()

    /** Null when the expression never matches (for example 31 February). */
    fun after(cron: Schedule.Cron, instant: Instant): Instant? {
        val expression = parsed.computeIfAbsent(cron.expression) { parser.parse(it) }
        var local = LocalDateTime.ofInstant(instant, cron.zone).truncatedTo(ChronoUnit.SECONDS).plusSeconds(1)
        val limit = local.plusYears(SEARCH_YEARS)
        while (local.isBefore(limit)) {
            val jump = expression.jumpFrom(local)
            if (jump != null) {
                local = jump
            } else if (resolve(local, cron.zone).isAfter(instant)) {
                return resolve(local, cron.zone)
            } else {
                local = local.plusSeconds(1)
            }
        }
        return null
    }

    private fun resolve(local: LocalDateTime, zone: ZoneId): Instant =
        ZonedDateTime.ofLocal(local, zone, null).toInstant()
}
