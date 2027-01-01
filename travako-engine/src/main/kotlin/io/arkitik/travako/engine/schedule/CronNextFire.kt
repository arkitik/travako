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
 * fires at the first valid time after the gap. A local time that occurs twice fires once, at its first occurrence,
 * unless the expression accepts every hour: such a job follows real time and also fires in the repeated hour.
 */
internal object CronNextFire {
    private val parsed = ConcurrentHashMap<String, CronExpression>()

    /** Null when the expression never matches (for example 31 February). */
    fun after(cron: Schedule.Cron, instant: Instant): Instant? {
        val expression = parsed.computeIfAbsent(cron.expression) { CronParser.parse(it) }
        val search = CronSearch(expression, cron.zone)
        val local = LocalDateTime.ofInstant(instant, cron.zone).truncatedTo(ChronoUnit.SECONDS).plusSeconds(1)
        val next = search.first(local, instant)
        if (next == null || !expression.everyHour) return next
        // The search runs along local time, so it passes by the repeated hour when the clocks go back before `next`.
        val change = cron.zone.rules.nextTransition(instant)
        if (change == null || !change.isOverlap || change.instant.isAfter(next)) return next
        return search.first(change.dateTimeAfter, change.instant.minusNanos(1))
    }
}

/** Looks for a match of [expression] along the local time of [zone]. */
private class CronSearch(private val expression: CronExpression, private val zone: ZoneId) {
    /** The first match at or after the local time [from] that is later than [after]. */
    fun first(from: LocalDateTime, after: Instant): Instant? {
        var local = from
        val limit = local.plusYears(SEARCH_YEARS)
        while (local.isBefore(limit)) {
            val jump = expression.jumpFrom(local)
            val found = if (jump == null) occurrence(local, after) else null
            if (found != null) return found
            local = jump ?: local.plusSeconds(1)
        }
        return null
    }

    private fun occurrence(local: LocalDateTime, after: Instant): Instant? {
        val first = ZonedDateTime.ofLocal(local, zone, null)
        val second = if (expression.everyHour) first.withLaterOffsetAtOverlap() else first
        return listOf(first, second).map { it.toInstant() }.firstOrNull { it.isAfter(after) }
    }
}
