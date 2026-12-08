package io.arkitik.travako.operation.job.operation

import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.radix.develop.operation.ext.runOperation
import io.arkitik.radix.develop.store.storeUpdater
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.sdk.domain.runner.SchedulerRunnerDomainSdk
import io.arkitik.travako.sdk.domain.runner.dto.RunnerDomainDto
import io.arkitik.travako.sdk.job.dto.JobRunnerKeyDto
import io.arkitik.travako.store.job.JobInstanceStore

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 27 6:51 PM, **Mon, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class RemoveRunnerJobsAssigneeOperationProvider(
    private val jobInstanceStore: JobInstanceStore,
    private val schedulerRunnerDomainSdk: SchedulerRunnerDomainSdk,
) {
    val removeRunnerJobsAssignee = operationBuilder<JobRunnerKeyDto, Unit> {
        mainOperation {
            val schedulerRunner = schedulerRunnerDomainSdk.fetchSchedulerRunner
                .runOperation(
                    RunnerDomainDto(
                        serverKey = serverKey,
                        runnerKey = runnerKey,
                        runnerHost = runnerHost
                    )
                )
            with(jobInstanceStore) {
                storeQuery.findAllByServerAndRunner(
                    serverKey = serverKey,
                    runner = schedulerRunner,
                ).map {
                    storeUpdater(it.identityUpdater()) {
                        JobStatus.WAITING.jobStatus()
                        removeRunnerAssignee()
                        update()
                    }
                }.update()
            }
        }
    }
}
