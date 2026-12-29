package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.PurgeResult
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.core.notInList
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import java.time.Instant

/** Oracle takes at most 1,000 values in one IN list. */
private const val IN_LIST_LIMIT = 1000

/** The [MaintenanceStore] role: reclaim expired leases, purge old rows. Each statement is idempotent. */
internal class ExposedMaintenanceStore(
    private val tx: Transactions,
    private val tables: Tables,
    private val clock: StoreClock,
) : MaintenanceStore {
    override fun reclaimExpired(cluster: String): Int = tx.run {
        val jobs = tables.jobs
        jobs.release(
            (jobs.cluster eq cluster) and (jobs.status eq JobStatus.RUNNING.name) and
                (jobs.leaseUntil less clock.now()),
            clock.now(),
        )
    }

    override fun purge(
        cluster: String,
        doneBefore: Instant,
        runnersBefore: Instant,
        keepJobs: Set<String>,
    ): PurgeResult = tx.run {
        val jobs = tables.jobs
        val runners = tables.runners
        val finished = listOf(JobStatus.DONE.name, JobStatus.FAILED.name)
        PurgeResult(
            jobs.deleteWhere {
                val old = (this.cluster eq cluster) and (status inList finished) and (updatedAt less doneBefore)
                keepJobs.chunked(IN_LIST_LIMIT).fold(old) { where, keys -> where and (jobKey notInList keys) }
            },
            runners.deleteWhere {
                (this.cluster eq cluster) and (state eq DOWN) and (lastHeartbeat less runnersBefore)
            },
        )
    }
}
