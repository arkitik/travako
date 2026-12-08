package io.arkitik.travako.operation.job.operation

import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.radix.develop.operation.ext.runOperation
import io.arkitik.travako.sdk.domain.runner.SchedulerRunnerDomainSdk
import io.arkitik.travako.sdk.domain.runner.dto.RunnerDomainDto
import io.arkitik.travako.sdk.job.dto.AssignedJobsToRunnerDto
import io.arkitik.travako.sdk.job.dto.AssignedRunnerJobDto
import io.arkitik.travako.sdk.job.dto.JobRunnerKeyDto
import io.arkitik.travako.store.job.query.JobInstanceStoreQuery

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 30 10:25 PM, **Thu, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class AssignedRunnerJobsOperationProvider(
    private val jobInstanceStoreQuery: JobInstanceStoreQuery,
    private val schedulerRunnerDomainSdk: SchedulerRunnerDomainSdk,
) {
    val assignedRunnerJobs = operationBuilder<JobRunnerKeyDto, AssignedJobsToRunnerDto> {
        mainOperation {
            val schedulerRunner = schedulerRunnerDomainSdk.fetchSchedulerRunner
                .runOperation(
                    RunnerDomainDto(
                        serverKey = serverKey,
                        runnerKey = runnerKey,
                        runnerHost = runnerHost
                    )
                )
            val jobKeys = jobInstanceStoreQuery.findAllByServerAndRunner(
                serverKey = serverKey,
                runner = schedulerRunner,
            ).map { jobInstance ->
                AssignedRunnerJobDto(jobInstance.jobKey, jobInstance.jobClassName)
            }
            AssignedJobsToRunnerDto(
                serverKey = serverKey,
                runnerKey = runnerKey,
                runnerHost = runnerHost,
                jobKeys = jobKeys,
            )
        }
    }
}
