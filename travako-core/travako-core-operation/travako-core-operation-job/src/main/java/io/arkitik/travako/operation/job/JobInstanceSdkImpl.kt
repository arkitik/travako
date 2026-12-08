package io.arkitik.travako.operation.job

import io.arkitik.radix.develop.operation.Operation
import io.arkitik.radix.develop.operation.OperationRole
import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.travako.operation.job.operation.AssignJobsToRunnerOperationProvider
import io.arkitik.travako.operation.job.operation.AssignedRunnerJobsOperationProvider
import io.arkitik.travako.operation.job.operation.IsJobAssignedToRunnerRole
import io.arkitik.travako.operation.job.operation.JobDetailsOperation
import io.arkitik.travako.operation.job.operation.MarkJobAsDoneWaitingOperationProvider
import io.arkitik.travako.operation.job.operation.MarkJobAsRunningOperationProvider
import io.arkitik.travako.operation.job.operation.MarkJobAsWaitingOperationProvider
import io.arkitik.travako.operation.job.operation.RegisterJobOperationProvider
import io.arkitik.travako.operation.job.operation.RemoveRunnerJobsAssigneeOperationProvider
import io.arkitik.travako.operation.job.operation.RunnerJobsWithDueNextExecutionTimeOperation
import io.arkitik.travako.operation.job.operation.ServerJobsOperationProvider
import io.arkitik.travako.operation.job.operation.UnregisterJobOperation
import io.arkitik.travako.operation.job.operation.UpdateJobOperationProvider
import io.arkitik.travako.operation.job.roles.JobRegisteredRole
import io.arkitik.travako.sdk.domain.job.JobDomainSdk
import io.arkitik.travako.sdk.domain.runner.SchedulerRunnerDomainSdk
import io.arkitik.travako.sdk.job.JobInstanceSdk
import io.arkitik.travako.sdk.job.dto.AssignedJobsToRunnerDto
import io.arkitik.travako.sdk.job.dto.JobDetails
import io.arkitik.travako.sdk.job.dto.JobKeyDto
import io.arkitik.travako.sdk.job.dto.JobRunnerKeyDto
import io.arkitik.travako.sdk.job.dto.JobServerRunnerKeyDto
import io.arkitik.travako.sdk.job.dto.JobServerRunnerKeyNextExecutionDto
import io.arkitik.travako.sdk.job.dto.UpdateJobParamsDto
import io.arkitik.travako.sdk.job.dto.UpdateJobRequest
import io.arkitik.travako.sdk.job.dto.UpdateJobTriggerDto
import io.arkitik.travako.sdk.job.event.JobEventSdk
import io.arkitik.travako.store.job.JobInstanceParamStore
import io.arkitik.travako.store.job.JobInstanceStore


/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 27 6:48 PM, **Mon, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class JobInstanceSdkImpl(
    jobInstanceStore: JobInstanceStore,
    schedulerRunnerDomainSdk: SchedulerRunnerDomainSdk,
    jobEventSdk: JobEventSdk,
    jobDomainSdk: JobDomainSdk,
    jobInstanceParamStore: JobInstanceParamStore,
) : JobInstanceSdk {
    private val updateJobOperationProvider = UpdateJobOperationProvider(
        jobInstanceStore = jobInstanceStore,
        jobDomainSdk = jobDomainSdk,
        jobInstanceParamStore = jobInstanceParamStore,
        jobEventSdk = jobEventSdk
    )

    override val registerJob =
        RegisterJobOperationProvider(
            jobInstanceStore = jobInstanceStore,
            jobInstanceParamStore = jobInstanceParamStore,
            jobEventSdk = jobEventSdk
        ).registerJob

    override val updateJobTrigger: Operation<UpdateJobTriggerDto, Unit> =
        updateJobOperationProvider.updateJobTrigger

    override val updateJobParams: Operation<UpdateJobParamsDto, Unit> =
        updateJobOperationProvider.updateJobParams

    override val removeRunnerJobsAssignee =
        RemoveRunnerJobsAssigneeOperationProvider(
            jobInstanceStore = jobInstanceStore,
            schedulerRunnerDomainSdk = schedulerRunnerDomainSdk,
        ).removeRunnerJobsAssignee

    private val markJobAsRunningOperationProvider = MarkJobAsRunningOperationProvider(
        jobInstanceStore = jobInstanceStore,
    )

    override val markJobAsWaiting: Operation<UpdateJobRequest, Unit> =
        MarkJobAsWaitingOperationProvider(
            jobInstanceStore = jobInstanceStore,
        ).markJobAsWaiting

    override val markJobAsRunning: Operation<UpdateJobRequest, Unit> =
        markJobAsRunningOperationProvider.markJobAsRunning

    override val markAssignedJobAsRunning: Operation<JobServerRunnerKeyDto, Boolean> =
        markJobAsRunningOperationProvider.markAssignedJobAsRunning

    override val markJobAsDone: Operation<JobKeyDto, Unit> =
        MarkJobAsDoneWaitingOperationProvider(
            jobInstanceStore = jobInstanceStore,
            jobDomainSdk = jobDomainSdk,
            jobEventSdk = jobEventSdk,
        ).markJobAsDone

    override val assignJobsToRunner =
        AssignJobsToRunnerOperationProvider(
            jobInstanceStore = jobInstanceStore,
            schedulerRunnerDomainSdk = schedulerRunnerDomainSdk,
        ).assignJobsToRunner

    override val assignedRunnerJobs: Operation<JobRunnerKeyDto, AssignedJobsToRunnerDto> =
        AssignedRunnerJobsOperationProvider(
            jobInstanceStoreQuery = jobInstanceStore.storeQuery,
            schedulerRunnerDomainSdk = schedulerRunnerDomainSdk,
        ).assignedRunnerJobs

    override val isJobAssignedToRunner =
        IsJobAssignedToRunnerRole(
            jobInstanceStoreQuery = jobInstanceStore.storeQuery,
            schedulerRunnerDomainSdk = schedulerRunnerDomainSdk,
        )

    override val serverJobs = ServerJobsOperationProvider(
        jobInstanceStoreQuery = jobInstanceStore.storeQuery,
        jobInstanceParamStoreQuery = jobInstanceParamStore.storeQuery,
    ).serverJobs
    override val jobRegistered: OperationRole<JobKeyDto, Boolean> =
        JobRegisteredRole(
            jobInstanceStoreQuery = jobInstanceStore.storeQuery,
        )

    override val runnerJobsWithDueNextExecutionTime: Operation<JobServerRunnerKeyNextExecutionDto, List<JobDetails>> =
        operationBuilder {
            mainOperation(
                RunnerJobsWithDueNextExecutionTimeOperation(
                    jobInstanceStoreQuery = jobInstanceStore.storeQuery,
                    schedulerRunnerDomainSdk = schedulerRunnerDomainSdk,
                    jobInstanceParamStoreQuery = jobInstanceParamStore.storeQuery,
                )
            )
        }
    override val unregisterJob: Operation<JobKeyDto, Unit> =
        operationBuilder {
            mainOperation(
                UnregisterJobOperation(
                    jobInstanceStore = jobInstanceStore,
                    jobEventSdk = jobEventSdk,
                    jobInstanceParamStore = jobInstanceParamStore
                )
            )
        }
    override val jobDetails: Operation<JobKeyDto, JobDetails> =
        operationBuilder {
            mainOperation(
                JobDetailsOperation(
                    jobDomainSdk = jobDomainSdk,
                    jobInstanceParamStoreQuery = jobInstanceParamStore.storeQuery,
                )
            )
        }
}
