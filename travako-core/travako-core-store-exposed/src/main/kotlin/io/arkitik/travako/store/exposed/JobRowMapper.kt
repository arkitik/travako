package io.arkitik.travako.store.exposed

import io.arkitik.travako.InvalidJobSpec
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import java.time.Duration

/** Rows of `travako_job` to [JobRecord]s, and the spec columns of a [JobSpec] to a statement. */
internal class JobRowMapper(val jobs: JobTable, private val damaged: DamagedRows = DamagedRows()) {
    /** The row is readable again, so it leaves the quarantine. */
    fun repaired(cluster: String, key: String) = damaged.clear(cluster, key)

    /** The record of [row]; a row that cannot be read raises a [StoreFailure] that names the job. */
    fun record(row: ResultRow): JobRecord = try {
        read(row)
    } catch (e: IllegalArgumentException) {
        throw unreadable(row, e)
    } catch (e: InvalidJobSpec) {
        throw unreadable(row, e)
    }

    /** Like [record], but logs a damaged row and returns null, so that other jobs go on (spec edge case). */
    fun recordOrNull(row: ResultRow): JobRecord? = try {
        record(row)
    } catch (e: StoreFailure) {
        damaged.report(row[jobs.cluster], row[jobs.jobKey], e.message)
        null
    }

    private fun unreadable(row: ResultRow, cause: Exception) =
        StoreFailure("job '${row[jobs.cluster]}/${row[jobs.jobKey]}' cannot be read: ${cause.message}", cause)

    private fun read(row: ResultRow): JobRecord = JobRecord(
        cluster = row[jobs.cluster],
        spec = spec(row),
        status = JobStatus.valueOf(row[jobs.status]),
        pauseRequested = row[jobs.pauseRequested].toInt() != 0,
        nextFireAt = row[jobs.nextFireAt],
        lastFireAt = row[jobs.lastFireAt],
        owner = row[jobs.owner],
        leaseUntil = row[jobs.leaseUntil],
        version = row[jobs.version],
        attempt = row[jobs.attempt],
        lastError = row[jobs.lastError],
        createdAt = row[jobs.createdAt],
        updatedAt = row[jobs.updatedAt],
    )

    private fun spec(row: ResultRow): JobSpec {
        val columns = ScheduleColumns(
            row[jobs.scheduleType], row[jobs.scheduleExpr], row[jobs.scheduleZone], row[jobs.initialDelayMs],
        )
        return JobSpec(
            key = row[jobs.jobKey],
            handler = row[jobs.handler],
            schedule = columns.toSchedule(),
            params = ParamsJson.decode(row[jobs.params]),
            misfire = misfire(row[jobs.misfirePolicy]),
            maxAttempts = row[jobs.maxAttempts],
            backoff = Duration.ofMillis(row[jobs.backoffMs]),
            timeout = row[jobs.timeoutMs]?.let { Duration.ofMillis(it) },
        )
    }

    /** Sets every spec column, or all but params; the same code serves an insert and an update. */
    fun fill(statement: UpdateBuilder<*>, spec: JobSpec, keepParams: Boolean = false) {
        val columns = ScheduleColumns.of(spec.schedule)
        statement[jobs.handler] = spec.handler
        statement[jobs.scheduleType] = columns.type
        statement[jobs.scheduleExpr] = columns.expr
        statement[jobs.scheduleZone] = columns.zone
        statement[jobs.initialDelayMs] = columns.initialDelayMs
        statement[jobs.misfirePolicy] = if (spec.misfire == JobSpec.Misfire.Skip) SKIP else FIRE_NOW
        statement[jobs.maxAttempts] = spec.maxAttempts
        statement[jobs.backoffMs] = spec.backoff.toMillis()
        statement[jobs.timeoutMs] = spec.timeout?.toMillis()
        if (!keepParams) statement[jobs.params] = ParamsJson.encode(spec.params)
    }

    /** Sets the whole row of a job that is created now; [id] is the generated key. */
    fun fillNew(statement: UpdateBuilder<*>, id: String, record: JobRecord) {
        statement[jobs.id] = id
        statement[jobs.cluster] = record.cluster
        statement[jobs.jobKey] = record.spec.key
        fill(statement, record.spec)
        statement[jobs.status] = record.status.name
        statement[jobs.pauseRequested] = 0
        statement[jobs.nextFireAt] = record.nextFireAt
        statement[jobs.version] = record.version
        statement[jobs.attempt] = record.attempt
        statement[jobs.createdAt] = record.createdAt
        statement[jobs.updatedAt] = record.updatedAt
    }

    private fun misfire(text: String): JobSpec.Misfire = when (text) {
        SKIP -> JobSpec.Misfire.Skip
        FIRE_NOW -> JobSpec.Misfire.FireNow
        else -> throw IllegalArgumentException("unknown misfire policy '$text'")
    }

    private companion object {
        const val SKIP = "SKIP"
        const val FIRE_NOW = "FIRE_NOW"
    }
}
