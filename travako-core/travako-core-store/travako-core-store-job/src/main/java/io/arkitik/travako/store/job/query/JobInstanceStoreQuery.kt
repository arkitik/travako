package io.arkitik.travako.store.job.query

import io.arkitik.radix.develop.store.query.StoreQuery
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:14 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface JobInstanceStoreQuery : StoreQuery<String, JobInstanceDomain> {
    fun findAllByServerAndStatusIn(
        serverKey: String,
        statuses: List<JobStatus>,
    ): List<JobInstanceDomain>

    fun findAllByServerAndRunner(
        serverKey: String,
        runner: SchedulerRunnerDomain,
    ): List<JobInstanceDomain>

    fun existsByServerAndJobKeyAndStatusIn(
        serverKey: String,
        jobKey: String,
        statuses: List<JobStatus>,
    ): Boolean

    fun existsByServerAndJobKeys(
        serverKey: String,
        jobKeys: List<String>,
    ): Boolean

    fun findAllByServerAndJobKeys(
        serverKey: String,
        jobKeys: List<String>,
    ): List<JobInstanceDomain>

    fun findByServerAndJobKey(
        serverKey: String,
        jobKey: String,
    ): JobInstanceDomain?

    fun existsByServerAndAssignedToRunnerAndJobKey(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        jobKey: String,
    ): Boolean

    fun findAllByServerAndRunnerAndStatusNextExecutionTimeIsBefore(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        status: JobStatus,
        nextExecutionTime: LocalDateTime,
    ): List<JobInstanceDomain>


    fun findByServerAndJobKeyAndStatus(
        serverKey: String,
        jobKey: String,
        status: JobStatus,
    ): JobInstanceDomain?

    fun findAllByServerAndRunnerStateIs(
        serverKey: String,
        instanceState: InstanceState,
    ): List<JobInstanceDomain>
}
