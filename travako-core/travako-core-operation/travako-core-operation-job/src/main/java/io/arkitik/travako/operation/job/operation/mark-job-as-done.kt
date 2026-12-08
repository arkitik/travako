package io.arkitik.travako.operation.job.operation

import io.arkitik.radix.develop.operation.ext.operateRole
import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.radix.develop.operation.ext.runOperation
import io.arkitik.radix.develop.store.storeUpdater
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.operation.job.roles.CheckJobRegisteredRole
import io.arkitik.travako.sdk.domain.job.JobDomainSdk
import io.arkitik.travako.sdk.domain.job.dto.JobDomainDto
import io.arkitik.travako.sdk.job.dto.JobKeyDto
import io.arkitik.travako.sdk.job.event.JobEventSdk
import io.arkitik.travako.sdk.job.event.dto.JobEventKeyDto
import io.arkitik.travako.store.job.JobInstanceStore
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 30 9:35 PM, **Thu, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class MarkJobAsDoneWaitingOperationProvider(
    private val jobInstanceStore: JobInstanceStore,
    private val jobDomainSdk: JobDomainSdk,
    private val jobEventSdk: JobEventSdk,
) {
    private val checkJobRegisteredRole = CheckJobRegisteredRole(jobInstanceStore.storeQuery)
    val markJobAsDone = operationBuilder<JobKeyDto, Unit> {
        install {
            checkJobRegisteredRole.operateRole(this)
        }

        mainOperation {

            with(jobInstanceStore) {
                val jobInstance = jobDomainSdk.fetchJobInstance
                    .runOperation(JobDomainDto(serverKey, jobKey))
                storeUpdater(jobInstance.identityUpdater()) {
                    JobStatus.DONE.jobStatus()
                    LocalDateTime.now().lastRunningTime()
                    removeRunnerAssignee()
                    update()
                }.update()
            }
            jobEventSdk.insertDeleteJobEvent.runOperation(JobEventKeyDto(serverKey, jobKey))
        }
    }
}
