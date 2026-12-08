package io.arkitik.travako.store.job

import io.arkitik.radix.develop.store.Store
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.store.job.creator.JobInstanceCreator
import io.arkitik.travako.store.job.query.JobInstanceStoreQuery
import io.arkitik.travako.store.job.updater.JobInstanceUpdater
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:10 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface JobInstanceStore : Store<String, JobInstanceDomain> {
    override val storeQuery: JobInstanceStoreQuery

    override fun identityCreator(): JobInstanceCreator

    override fun JobInstanceDomain.identityUpdater(): JobInstanceUpdater

    fun deleteAllByLastRunningDateAndStatus(
        lastRunningTime: LocalDateTime,
        statuses: List<JobStatus>,
        serverKey: String,
    )

    /**
     * Updates the job status only if the job current status is one of [currentStatuses].
     * [lastRunningTime] is updated only when not null.
     *
     * @return true if the job has been updated
     */
    fun updateJobStatus(
        serverKey: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
        lastRunningTime: LocalDateTime? = null,
    ): Boolean

    /**
     * Same as [updateJobStatus], and the job must be assigned to the runner identified by [runnerKey] and [runnerHost].
     *
     * @return true if the job has been updated
     */
    fun updateAssignedJobStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
    ): Boolean
}
