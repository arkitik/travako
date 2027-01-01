package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec
import io.arkitik.travako.Schedule
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import java.time.DateTimeException
import java.time.Duration
import java.time.Instant
import java.time.ZoneId

/** A [Schedule] as the four schedule columns of `travako_job` (data-model.md `travako_job.schedule_*`). */
internal data class ScheduleColumns(
    val type: String,
    val expr: String,
    val zone: String?,
    val initialDelayMs: Long?,
) {
    /** Throws [IllegalArgumentException] when the columns do not describe a schedule. */
    fun toSchedule(): Schedule = try {
        build()
    } catch (e: DateTimeException) {
        throw damaged(e)
    } catch (e: IllegalStateException) {
        throw damaged(e)
    } catch (e: InvalidJobSpec) {
        throw damaged(e)
    }

    /** Sets the four columns, for an insert or an update. */
    fun writeTo(statement: UpdateBuilder<*>, jobs: JobTable) {
        statement[jobs.scheduleType] = type
        statement[jobs.scheduleExpr] = expr
        statement[jobs.scheduleZone] = zone
        statement[jobs.initialDelayMs] = initialDelayMs
    }

    private fun build(): Schedule = when (type) {
        CRON -> Schedule.Cron(expr, ZoneId.of(checkNotNull(zone) { "no zone" }))
        FIXED_RATE -> Schedule.FixedRate(Duration.parse(expr), initial())
        FIXED_DELAY -> Schedule.FixedDelay(Duration.parse(expr), initial())
        ONCE -> Schedule.Once(Instant.parse(expr))
        else -> throw IllegalArgumentException("unknown schedule type '$type'")
    }

    private fun damaged(cause: Exception) =
        IllegalArgumentException("damaged schedule '$type' '$expr': ${cause.message}", cause)

    private fun initial(): Duration = Duration.ofMillis(initialDelayMs ?: 0L)

    companion object {
        private const val CRON = "CRON"
        private const val FIXED_RATE = "FIXED_RATE"
        private const val FIXED_DELAY = "FIXED_DELAY"
        private const val ONCE = "ONCE"

        fun of(row: ResultRow, jobs: JobTable) = ScheduleColumns(
            row[jobs.scheduleType], row[jobs.scheduleExpr], row[jobs.scheduleZone], row[jobs.initialDelayMs],
        )

        fun of(schedule: Schedule): ScheduleColumns = when (schedule) {
            is Schedule.Cron -> ScheduleColumns(CRON, schedule.expression, schedule.zone.id, null)
            is Schedule.FixedRate ->
                ScheduleColumns(FIXED_RATE, schedule.period.toString(), null, schedule.initialDelay.toMillis())

            is Schedule.FixedDelay ->
                ScheduleColumns(FIXED_DELAY, schedule.delay.toString(), null, schedule.initialDelay.toMillis())

            is Schedule.Once -> ScheduleColumns(ONCE, schedule.at.toString(), null, null)
        }
    }
}
