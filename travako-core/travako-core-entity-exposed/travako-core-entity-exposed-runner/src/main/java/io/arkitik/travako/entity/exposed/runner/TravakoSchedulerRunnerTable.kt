package io.arkitik.travako.entity.exposed.runner

import io.arkitik.radix.develop.exposed.table.RadixTable
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.protocol.naming.strategy.TravakoExposedNamingStrategy
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.javatime.datetime

class TravakoSchedulerRunnerTable(
    travakoExposedNamingStrategy: TravakoExposedNamingStrategy,
) : RadixTable<String, SchedulerRunnerDomain>(
    travakoExposedNamingStrategy.provideTableName(TravakoSchedulerRunner::class)
) {

    override val uuid = varchar("uuid", 255)
    val runnerKey = varchar("runner_key", 255)
    val instanceState = enumerationByName("instance_state", 50, InstanceState::class)
    val runnerHost = varchar("runner_host", 255)
    val serverKey = varchar("server_key", 255)

    val lastHeartbeatTime = datetime("last_heartbeat_time")
        .nullable()

    init {
        uniqueIndex("travako_scheduler_runner_key_server_unique", runnerKey, serverKey, runnerHost)
    }

    override fun mapToIdentity(
        resultRow: ResultRow,
        database: Database?,
    ): SchedulerRunnerDomain {
        return TravakoSchedulerRunner(
            uuid = resultRow[uuid],
            runnerKey = resultRow[runnerKey],
            instanceState = resultRow[instanceState],
            runnerHost = resultRow[runnerHost],
            serverKey = resultRow[serverKey],
            lastHeartbeatTime = resultRow[lastHeartbeatTime],
            database = database,
            creationDate = resultRow[creationDate]
        )
    }
}
