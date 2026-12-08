package io.arkitik.travako.adapter.job.query

import io.arkitik.radix.adapter.shared.query.StoreQueryImpl
import io.arkitik.travako.adapter.job.repository.TravakoJobInstanceRepository
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.entity.job.TravakoJobInstance
import io.arkitik.travako.store.job.query.JobInstanceStoreQuery
import org.springframework.data.domain.PageRequest
import org.springframework.data.domain.Sort
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:19 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class JobInstanceStoreQueryImpl(
    private val travakoJobInstanceRepository: TravakoJobInstanceRepository,
) : StoreQueryImpl<String, JobInstanceDomain, TravakoJobInstance>(travakoJobInstanceRepository),
    JobInstanceStoreQuery {

    override fun findAllByServerAndStatusIn(serverKey: String, statuses: List<JobStatus>) =
        travakoJobInstanceRepository.findAllByServerKeyAndJobStatusIn(serverKey, statuses)

    override fun findAllByServerAndRunner(serverKey: String, runner: SchedulerRunnerDomain) =
        travakoJobInstanceRepository.findAllByServerKeyAndAssignedTo(
            serverKey = serverKey,
            runner = runner
        )

    override fun existsByServerAndJobKeyAndStatusIn(
        serverKey: String,
        jobKey: String,
        statuses: List<JobStatus>,
    ) =
        travakoJobInstanceRepository.existsByServerKeyAndJobKeyAndJobStatusIn(
            serverKey = serverKey,
            jobKey = jobKey,
            jobStatus = statuses
        )

    override fun existsByServerAndJobKeys(serverKey: String, jobKeys: List<String>) =
        travakoJobInstanceRepository.existsByServerKeyAndJobKeyIn(
            serverKey = serverKey,
            jobKeys = jobKeys
        )

    override fun findAllByServerAndJobKeys(serverKey: String, jobKeys: List<String>) =
        travakoJobInstanceRepository.findAllByServerKeyAndJobKeyIn(
            serverKey = serverKey,
            jobKeys = jobKeys
        )

    override fun findByServerAndJobKey(serverKey: String, jobKey: String) =
        travakoJobInstanceRepository.findByServerKeyAndJobKey(
            serverKey = serverKey,
            jobKey = jobKey
        )

    override fun existsByServerAndAssignedToRunnerAndJobKey(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        jobKey: String,
    ) = travakoJobInstanceRepository.existsByServerKeyAndAssignedToAndJobKey(
        serverKey = serverKey,
        runner = runner,
        jobKey = jobKey
    )

    override fun findAllByServerAndRunnerAndStatusNextExecutionTimeIsBefore(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        status: JobStatus,
        nextExecutionTime: LocalDateTime,
    ) = travakoJobInstanceRepository.findAllByNextExecutionTimeBeforeAndJobStatusAndServerKeyAndAssignedTo(
        serverKey = serverKey,
        runner = runner,
        nextExecutionTime = nextExecutionTime,
        jobStatus = status,
        pageable = PageRequest.of(
            0,
            Int.MAX_VALUE,
            Sort.by(
                Sort.Direction.ASC,
                JobInstanceDomain::nextExecutionTime.name
            )
        )
    )

    override fun findByServerAndJobKeyAndStatus(
        serverKey: String,
        jobKey: String,
        status: JobStatus,
    ) = travakoJobInstanceRepository.findFirstByServerKeyAndJobKeyAndJobStatus(
        serverKey,
        jobKey,
        status
    )

    override fun findAllByServerAndRunnerStateIs(
        serverKey: String,
        instanceState: InstanceState,
    ): List<JobInstanceDomain> {
        return travakoJobInstanceRepository.findAllByServerKeyAndAssignedToInstanceState(
            serverKey = serverKey,
            instanceState = instanceState
        )
    }

}
