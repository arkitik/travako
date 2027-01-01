package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.UpsertResult
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.notInList
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

/** The [JobStore] role over `travako_job`. */
internal class ExposedJobStore(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val clock: StoreClock,
) : JobStore {
    private val upserts = JobUpserts(tx, jobs, mapper, clock)
    private val changes = JobChanges(tx, jobs, clock)
    private val pauses = JobPauses(tx, jobs, clock)

    override fun upsertJob(job: NewJob): UpsertResult = upserts.upsert(job)

    override fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean =
        changes.updateSchedule(cluster, key, schedule, nextFireAt)

    override fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean =
        changes.updateParams(cluster, key, params)

    override fun deleteJob(cluster: String, key: String): Boolean =
        tx.run { jobs.deleteWhere { (this.cluster eq cluster) and (jobKey eq key) } > 0 }

    override fun find(cluster: String, key: String): JobRecord? = tx.run {
        jobs.selectAll().where { (jobs.cluster eq cluster) and (jobs.jobKey eq key) }
            .singleOrNull()?.let { mapper.record(it) }
    }

    override fun list(cluster: String, filter: JobFilter): List<JobRecord> = tx.run {
        jobs.selectAll().where { matching(cluster, filter) }
            .orderBy(jobs.jobKey to SortOrder.ASC).limit(filter.limit)
            .mapNotNull { mapper.recordOrNull(it) }
    }

    private fun matching(cluster: String, filter: JobFilter): Op<Boolean> {
        var where: Op<Boolean> = jobs.cluster eq cluster
        if (filter.status.isNotEmpty()) where = where and (jobs.status inList filter.status.map { it.name })
        filter.handler?.let { where = where and (jobs.handler eq it) }
        filter.dueBefore?.let { where = where and (jobs.nextFireAt less it) }
        if (filter.excludeHandlers.isNotEmpty()) where = where and (jobs.handler notInList filter.excludeHandlers)
        return where
    }

    override fun setPaused(cluster: String, key: String, paused: Boolean): Boolean =
        pauses.setPaused(cluster, key, paused)

    override fun triggerNow(cluster: String, key: String): Boolean = tx.run {
        jobs.update({ at(cluster, key) and (jobs.status eq JobStatus.WAITING.name) }) {
            it[nextFireAt] = clock.now()
            it[version] = version + 1
            it[updatedAt] = clock.now()
        } > 0
    }

    private fun at(cluster: String, key: String) = (jobs.cluster eq cluster) and (jobs.jobKey eq key)
}
