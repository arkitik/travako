package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

private const val CHANGE_ATTEMPTS = 5

/**
 * Changes of one part of a job. Each writes only its own columns, so it cannot undo another change made at the same
 * time, and neither inserts, so a cancelled job stays cancelled. The row is updated by its id (design 6.4).
 */
internal class JobChanges(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val clock: StoreClock,
) {
    fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean = tx.run {
        val row = read(cluster, key) ?: return@run false
        jobs.update({ jobs.id eq row[jobs.id] }) {
            it[this.params] = ParamsJson.encode(params)
            it[updatedAt] = clock.now()
        } > 0
    }

    /** Looks again when the job was claimed, completed, paused, rescheduled or deleted since it was read. */
    fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean {
        repeat(CHANGE_ATTEMPTS) {
            val row = tx.run { read(cluster, key) } ?: return false
            if (reschedule(row, ScheduleColumns.of(schedule), nextFireAt)) return true
        }
        throw StoreFailure("job '$key' kept changing while its schedule was changed")
    }

    private fun read(cluster: String, key: String): ResultRow? =
        jobs.selectAll().where { (jobs.cluster eq cluster) and (jobs.jobKey eq key) }.singleOrNull()

    /** A changed schedule leaves its first fire on a running row, which `complete` then keeps (rule 15). */
    private fun reschedule(row: ResultRow, schedule: ScheduleColumns, at: Instant): Boolean = tx.run {
        val running = row[jobs.status] == JobStatus.RUNNING.name
        jobs.update({ unchanged(row) }) {
            schedule.writeTo(it, jobs)
            it[updatedAt] = clock.now()
            if (!running || schedule != ScheduleColumns.of(row, jobs)) {
                it[nextFireAt] = at
                it[attempt] = 0
            }
            if (!running) {
                if (row[status] != JobStatus.PAUSED.name) it[status] = JobStatus.WAITING.name
                if (movesToLastFire(row[nextFireAt], row[lastFireAt], at)) it[lastFireAt] = null
                it[version] = version + 1
            }
        } > 0
    }

    /** What the update was decided on still holds: the status, and the schedule that was compared. */
    private fun unchanged(row: ResultRow) = (jobs.id eq row[jobs.id]) and (jobs.status eq row[jobs.status]) and
        (jobs.scheduleType eq row[jobs.scheduleType]) and (jobs.scheduleExpr eq row[jobs.scheduleExpr]) and
        (jobs.scheduleZone eq row[jobs.scheduleZone]) and (jobs.initialDelayMs eq row[jobs.initialDelayMs])
}
