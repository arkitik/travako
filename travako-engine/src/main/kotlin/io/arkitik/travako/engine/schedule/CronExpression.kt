package io.arkitik.travako.engine.schedule

import java.time.LocalDateTime
import java.time.temporal.ChronoUnit

private const val SECOND = 0
private const val MINUTE = 1
private const val HOUR = 2
private const val DAY = 3
private const val MONTH = 4
private const val WEEKDAY = 5
private const val DAYS_IN_WEEK = 7
private const val HOURS_IN_DAY = 24

/** A parsed six-field cron expression (`fields` in cron order); day of month and weekday must both match. */
internal class CronExpression(private val fields: List<CronField>) {
    init {
        require(fields.size == WEEKDAY + 1) { "a cron expression has 6 fields" }
    }

    /** The hour field accepts every hour. */
    val everyHour: Boolean get() = fields[HOUR].size == HOURS_IN_DAY

    /** Null when [time] matches, otherwise the next local time worth examining (never later than the next match). */
    fun jumpFrom(time: LocalDateTime): LocalDateTime? = when {
        !matches(MONTH, time.monthValue) -> time.toLocalDate().withDayOfMonth(1).plusMonths(1).atStartOfDay()
        !dayMatches(time) -> time.toLocalDate().plusDays(1).atStartOfDay()
        !matches(HOUR, time.hour) -> time.truncatedTo(ChronoUnit.HOURS).plusHours(1)
        !matches(MINUTE, time.minute) -> time.truncatedTo(ChronoUnit.MINUTES).plusMinutes(1)
        !matches(SECOND, time.second) -> time.plusSeconds(1)
        else -> null
    }

    private fun matches(field: Int, value: Int): Boolean = fields[field].matches(value)

    private fun dayMatches(time: LocalDateTime): Boolean =
        matches(DAY, time.dayOfMonth) && matches(WEEKDAY, time.dayOfWeek.value % DAYS_IN_WEEK)
}
