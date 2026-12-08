package io.arkitik.travako.adapter.job.repository

import io.arkitik.radix.adapter.shared.repository.RadixRepository
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.entity.job.TravakoJobInstance
import org.springframework.data.domain.Pageable
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:17 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface TravakoJobInstanceRepository : RadixRepository<String, TravakoJobInstance> {
    fun findAllByServerKeyAndJobStatusIn(serverKey: String, jobStatus: List<JobStatus>): List<TravakoJobInstance>

    fun findAllByServerKeyAndAssignedTo(
        serverKey: String,
        runner: SchedulerRunnerDomain,
    ): List<TravakoJobInstance>

    fun existsByServerKeyAndJobKeyAndJobStatusIn(
        serverKey: String,
        jobKey: String,
        jobStatus: List<JobStatus>,
    ): Boolean

    fun existsByServerKeyAndJobKeyIn(serverKey: String, jobKeys: List<String>): Boolean

    fun findAllByServerKeyAndJobKeyIn(serverKey: String, jobKeys: List<String>): List<TravakoJobInstance>

    fun findByServerKeyAndJobKey(serverKey: String, jobKey: String): TravakoJobInstance?

    fun existsByServerKeyAndAssignedToAndJobKey(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        jobKey: String,
    ): Boolean

    fun findAllByNextExecutionTimeBeforeAndJobStatusAndServerKeyAndAssignedTo(
        nextExecutionTime: LocalDateTime,
        jobStatus: JobStatus,
        serverKey: String,
        runner: SchedulerRunnerDomain,
        pageable: Pageable,
    ): List<TravakoJobInstance>

    fun findFirstByServerKeyAndJobKeyAndJobStatusIn(
        serverKey: String,
        jobKey: String,
        jobStatuses: List<JobStatus>,
    ): TravakoJobInstance?

    fun findFirstByServerKeyAndJobKeyAndJobStatusInAndAssignedToRunnerKeyAndAssignedToRunnerHost(
        serverKey: String,
        jobKey: String,
        jobStatuses: List<JobStatus>,
        runnerKey: String,
        runnerHost: String,
    ): TravakoJobInstance?

    fun findFirstByServerKeyAndJobKeyAndJobStatus(
        serverKey: String,
        jobKey: String,
        jobStatus: JobStatus,
    ): JobInstanceDomain?

    fun deleteAllByLastRunningTimeBeforeAndJobStatusInAndServerKey(
        lastRunningTimeBefore: LocalDateTime,
        jobStatuses: List<JobStatus>,
        serverKey: String,
    )

    fun findAllByServerKeyAndAssignedToInstanceState(
        serverKey: String,
        instanceState: InstanceState,
    ): List<TravakoJobInstance>
}
