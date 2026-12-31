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
import org.jetbrains.exposed.v1.jdbc.select
import java.time.Instant

/** The [MaintenanceStore] role: reclaim expired leases, purge old rows. Each statement is idempotent. */
internal class ExposedMaintenanceStore(
    private val tx: Transactions,
    private val tables: Tables,
    private val clock: StoreClock,
) : MaintenanceStore {
    override fun reclaimExpired(cluster: String): Int = tx.run {
        val jobs = tables.jobs
        val now = clock.now()
        val expired = (jobs.status eq JobStatus.RUNNING.name) and (jobs.leaseUntil less now)
        jobs.release((jobs.cluster eq cluster) and expired, expired, now)
    }

    override fun purge(
        cluster: String,
        doneBefore: Instant,
        runnersBefore: Instant,
        keepJobs: Set<String>,
    ): PurgeResult = PurgeResult(purgeJobs(cluster, doneBefore, keepJobs), purgeRunners(cluster, runnersBefore))

    /**
     * In batches, each in its own transaction, so that no purge holds many row locks for long. A batch is read
     * without locks and deleted by primary key; the delete repeats that the job is still finished and old, since it may
     * have been scheduled again after the read.
     */
    private fun purgeJobs(cluster: String, doneBefore: Instant, keepJobs: Set<String>): Int {
        val jobs = tables.jobs
        val finished = listOf(JobStatus.DONE.name, JobStatus.FAILED.name)
        val old = (jobs.status inList finished) and (jobs.updatedAt less doneBefore)
        val purged = keepJobs.chunked(IN_LIST_LIMIT)
            .fold((jobs.cluster eq cluster) and old) { where, keys -> where and (jobs.jobKey notInList keys) }
        var deleted = 0
        do {
            val read = tx.run {
                val ids = jobs.select(jobs.id).where { purged }.limit(IN_LIST_LIMIT).map { it[jobs.id] }.sorted()
                if (ids.isNotEmpty()) deleted += jobs.deleteWhere { (id inList ids) and old }
                ids.size
            }
        } while (read == IN_LIST_LIMIT)
        return deleted
    }

    private fun purgeRunners(cluster: String, runnersBefore: Instant): Int = tx.run {
        tables.runners.deleteWhere {
            (this.cluster eq cluster) and (state eq DOWN) and (lastHeartbeat less runnersBefore)
        }
    }
}
