package io.arkitik.travako.operation.job.operation

import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.radix.develop.shared.ext.unprocessableEntity
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.operation.job.errors.JobErrors
import io.arkitik.travako.sdk.job.dto.JobServerRunnerKeyDto
import io.arkitik.travako.sdk.job.dto.UpdateJobRequest
import io.arkitik.travako.store.job.JobInstanceStore

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 30 9:35 PM, **Thu, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class MarkJobAsRunningOperationProvider(
    private val jobInstanceStore: JobInstanceStore,
) {
    val markJobAsRunning = operationBuilder<UpdateJobRequest, Unit> {
        mainOperation {
            val updated = jobInstanceStore.updateJobStatus(
                serverKey = jobKey.serverKey,
                jobKey = jobKey.jobKey,
                currentStatuses = JobStatus.repeatable(),
                jobStatus = JobStatus.RUNNING,
                nextExecutionTime = nextExecutionTime,
            )
            if (!updated) {
                throw JobErrors.JOB_IS_NOT_REGISTERED.unprocessableEntity()
            }
        }
    }

    val markAssignedJobAsRunning = operationBuilder<JobServerRunnerKeyDto, Boolean> {
        mainOperation {
            jobInstanceStore.updateAssignedJobStatus(
                serverKey = serverKey,
                runnerKey = runnerKey,
                runnerHost = runnerHost,
                jobKey = jobKey,
                currentStatuses = JobStatus.repeatable(),
                jobStatus = JobStatus.RUNNING,
                nextExecutionTime = null,
            )
        }
    }
}
