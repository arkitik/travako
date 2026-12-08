package io.arkitik.travako.adapter.job

import io.arkitik.radix.adapter.shared.StoreImpl
import io.arkitik.travako.adapter.job.creator.JobInstanceCreatorImpl
import io.arkitik.travako.adapter.job.query.JobInstanceStoreQueryImpl
import io.arkitik.travako.adapter.job.repository.TravakoJobInstanceRepository
import io.arkitik.travako.adapter.job.updater.JobInstanceUpdaterImpl
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.entity.job.TravakoJobInstance
import io.arkitik.travako.store.job.JobInstanceStore
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 27 7:18 PM, **Mon, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class JobInstanceStoreImpl(
    private val travakoJobInstanceRepository: TravakoJobInstanceRepository,
) : StoreImpl<String, JobInstanceDomain, TravakoJobInstance>(travakoJobInstanceRepository), JobInstanceStore {
    override val storeQuery =
        JobInstanceStoreQueryImpl(travakoJobInstanceRepository)

    override fun JobInstanceDomain.map() = this as TravakoJobInstance

    override fun identityCreator() =
        JobInstanceCreatorImpl()

    override fun JobInstanceDomain.identityUpdater() =
        JobInstanceUpdaterImpl(map())

    override fun deleteAllByLastRunningDateAndStatus(
        lastRunningTime: LocalDateTime,
        statuses: List<JobStatus>,
        serverKey: String,
    ) {
        travakoJobInstanceRepository.deleteAllByLastRunningTimeBeforeAndJobStatusInAndServerKey(
            lastRunningTimeBefore = lastRunningTime,
            jobStatuses = statuses,
            serverKey = serverKey,
        )
    }

    override fun updateJobStatus(
        serverKey: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
        lastRunningTime: LocalDateTime?,
    ): Boolean =
        travakoJobInstanceRepository.findFirstByServerKeyAndJobKeyAndJobStatusIn(
            serverKey = serverKey,
            jobKey = jobKey,
            jobStatuses = currentStatuses,
        ).updateStatus(jobStatus, nextExecutionTime, lastRunningTime)

    override fun updateAssignedJobStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
    ): Boolean =
        travakoJobInstanceRepository.findFirstByServerKeyAndJobKeyAndJobStatusInAndAssignedToRunnerKeyAndAssignedToRunnerHost(
            serverKey = serverKey,
            jobKey = jobKey,
            jobStatuses = currentStatuses,
            runnerKey = runnerKey,
            runnerHost = runnerHost,
        ).updateStatus(jobStatus, nextExecutionTime, null)

    private fun TravakoJobInstance?.updateStatus(
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
        lastRunningTime: LocalDateTime?,
    ): Boolean {
        val jobInstance = this ?: return false
        jobInstance.jobStatus = jobStatus
        jobInstance.nextExecutionTime = nextExecutionTime
        lastRunningTime?.let { jobInstance.lastRunningTime = it }
        travakoJobInstanceRepository.save(jobInstance)
        return true
    }
}
