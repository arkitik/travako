package io.arkitik.travako.operation.job.operation

import io.arkitik.radix.develop.operation.Operation
import io.arkitik.radix.develop.operation.ext.runOperation
import io.arkitik.radix.develop.shared.ext.resourceNotFound
import io.arkitik.radix.develop.store.storeUpdaterWithUpdate
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.operation.job.errors.JobErrors
import io.arkitik.travako.sdk.job.dto.JobKeyDto
import io.arkitik.travako.sdk.job.event.JobEventSdk
import io.arkitik.travako.sdk.job.event.dto.JobEventKeyDto
import io.arkitik.travako.store.job.JobInstanceParamStore
import io.arkitik.travako.store.job.JobInstanceStore

/**
 * Created By Ibrahim Al-Tamimi 
 * Created At 11:45 AM, 27/08/2024
 */
internal class UnregisterJobOperation(
    private val jobInstanceStore: JobInstanceStore,
    private val jobEventSdk: JobEventSdk,
    private val jobInstanceParamStore: JobInstanceParamStore,
) : Operation<JobKeyDto, Unit> {
    override fun JobKeyDto.operate() {
        val jobInstance = with(jobInstanceStore) {
            val jobInstanceDomain = storeQuery.findByServerAndJobKey(
                serverKey = serverKey,
                jobKey = jobKey
            ).resourceNotFound(JobErrors.JOB_IS_NOT_REGISTERED)
            storeUpdaterWithUpdate(jobInstanceDomain.identityUpdater()) {
                JobStatus.DOWN.jobStatus()
                removeRunnerAssignee()
                removeNextExecutionTime()
                update()
            }
        }
        with(jobInstanceParamStore) {
            storeQuery.findAllByJobInstance(jobInstance).deleteAll()
        }
        jobEventSdk.insertDeleteJobEvent.runOperation(JobEventKeyDto(serverKey, jobKey))
    }
}
