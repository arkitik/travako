package io.arkitik.travako.adapter.exposed.job

import io.arkitik.radix.adapter.exposed.ExposedStore
import io.arkitik.radix.develop.exposed.table.ensureInTransaction
import io.arkitik.travako.adapter.exposed.job.creator.JobInstanceCreatorImpl
import io.arkitik.travako.adapter.exposed.job.query.JobInstanceStoreQueryImpl
import io.arkitik.travako.adapter.exposed.job.updater.JobInstanceUpdaterImpl
import io.arkitik.travako.core.domain.job.JobInstanceDomain
import io.arkitik.travako.core.domain.job.embedded.JobStatus
import io.arkitik.travako.entity.exposed.job.TravakoJobInstance
import io.arkitik.travako.entity.exposed.job.TravakoJobInstanceTable
import io.arkitik.travako.protocol.naming.strategy.TravakoExposedNamingStrategy
import io.arkitik.travako.store.job.JobInstanceStore
import io.arkitik.travako.store.job.creator.JobInstanceCreator
import io.arkitik.travako.store.job.query.JobInstanceStoreQuery
import io.arkitik.travako.store.job.updater.JobInstanceUpdater
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.OrOp
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.inSubQuery
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.statements.UpdateBuilder
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.deleteWhere
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 27 7:18 PM, **Mon, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class JobInstanceStoreImpl(
    database: Database?,
    travakoExposedNamingStrategy: TravakoExposedNamingStrategy,
) : ExposedStore<String, JobInstanceDomain, TravakoJobInstanceTable>(
    identityTable = TravakoJobInstanceTable(travakoExposedNamingStrategy),
    database = database
), JobInstanceStore {

    private fun JobInstanceDomain.map() = this as TravakoJobInstance

    override val storeQuery: JobInstanceStoreQuery =
        JobInstanceStoreQueryImpl(
            database = database,
            identityTable = identityTable,
        )

    override fun identityCreator(): JobInstanceCreator =
        JobInstanceCreatorImpl(
            identityTable = identityTable,
            database = database
        )

    override fun JobInstanceDomain.identityUpdater(): JobInstanceUpdater =
        JobInstanceUpdaterImpl(map())

    override fun <K : Any> UpdateBuilder<K>.createEntity(identity: JobInstanceDomain) {
        identity as TravakoJobInstance
        this[identityTable.serverKey] = identity.serverKey
        this[identityTable.jobKey] = identity.jobKey
        this[identityTable.jobClassName] = identity.jobClassName

        this[identityTable.jobTrigger] = identity.jobTrigger
        this[identityTable.jobStatus] = identity.jobStatus
        this[identityTable.jobTriggerType] = identity.jobTriggerType
        this[identityTable.assignedTo] = identity.assignedToUuid
        this[identityTable.lastRunningTime] = identity.lastRunningTime
        this[identityTable.nextExecutionTime] = identity.nextExecutionTime
        this[identityTable.singleRun] = identity.singleRun
    }

    override fun <K : Any> UpdateBuilder<K>.updateEntity(identity: JobInstanceDomain) {
        identity as TravakoJobInstance
        this[identityTable.jobTrigger] = identity.jobTrigger
        this[identityTable.jobStatus] = identity.jobStatus
        this[identityTable.jobTriggerType] = identity.jobTriggerType
        this[identityTable.assignedTo] = identity.assignedToUuid
        this[identityTable.lastRunningTime] = identity.lastRunningTime
        this[identityTable.nextExecutionTime] = identity.nextExecutionTime
        this[identityTable.singleRun] = identity.singleRun
    }

    override fun deleteAllByLastRunningDateAndStatus(
        lastRunningTime: LocalDateTime,
        statuses: List<JobStatus>,
        serverKey: String,
    ) {
        ensureInTransaction(database) {
            identityTable.deleteWhere {
                (identityTable.lastRunningTime lessEq lastRunningTime)
                    .and(OrOp(statuses.map { identityTable.jobStatus eq it }))
                    .and(identityTable.serverKey.eq(serverKey))
            }
        }
    }

    override fun updateJobStatus(
        serverKey: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
        lastRunningTime: LocalDateTime?,
    ): Boolean = updateJobStatusWhere(
        where = jobStatusCondition(serverKey, jobKey, currentStatuses),
        jobStatus = jobStatus,
        nextExecutionTime = nextExecutionTime,
        lastRunningTime = lastRunningTime,
    )

    override fun updateAssignedJobStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
    ): Boolean {
        val runnerTable = identityTable.runnerTable
        val assignedRunner = runnerTable.select(runnerTable.uuid)
            .where {
                (runnerTable.serverKey eq serverKey)
                    .and(runnerTable.runnerKey eq runnerKey)
                    .and(runnerTable.runnerHost eq runnerHost)
            }
        return updateJobStatusWhere(
            where = jobStatusCondition(serverKey, jobKey, currentStatuses)
                .and(identityTable.assignedTo inSubQuery assignedRunner),
            jobStatus = jobStatus,
            nextExecutionTime = nextExecutionTime,
            lastRunningTime = null,
        )
    }

    private fun jobStatusCondition(
        serverKey: String,
        jobKey: String,
        currentStatuses: List<JobStatus>,
    ): Op<Boolean> =
        (identityTable.serverKey eq serverKey)
            .and(identityTable.jobKey eq jobKey)
            .and(identityTable.jobStatus inList currentStatuses)

    private fun updateJobStatusWhere(
        where: Op<Boolean>,
        jobStatus: JobStatus,
        nextExecutionTime: LocalDateTime?,
        lastRunningTime: LocalDateTime?,
    ): Boolean = ensureInTransaction(database) {
        identityTable.update({ where }) {
            it[identityTable.jobStatus] = jobStatus
            it[identityTable.nextExecutionTime] = nextExecutionTime
            lastRunningTime?.let { time -> it[identityTable.lastRunningTime] = time }
        } > 0
    }
}
