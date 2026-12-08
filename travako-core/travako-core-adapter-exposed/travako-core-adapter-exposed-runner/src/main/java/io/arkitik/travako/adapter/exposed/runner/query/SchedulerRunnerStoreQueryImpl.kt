package io.arkitik.travako.adapter.exposed.runner.query

import io.arkitik.radix.adapter.exposed.query.ExposedStoreQuery
import io.arkitik.radix.develop.exposed.table.ensureInTransaction
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.entity.exposed.runner.TravakoSchedulerRunnerTable
import io.arkitik.travako.store.runner.query.SchedulerRunnerStoreQuery
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:19 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class SchedulerRunnerStoreQueryImpl(
    database: Database?,
    identityTable: TravakoSchedulerRunnerTable,
) : ExposedStoreQuery<String, SchedulerRunnerDomain, TravakoSchedulerRunnerTable>(
    identityTable = identityTable,
    database = database
), SchedulerRunnerStoreQuery {

    override fun findAllByServer(serverKey: String): List<SchedulerRunnerDomain> {
        return ensureInTransaction(database) {
            identityTable.selectAll()
                .where {
                    identityTable.serverKey eq serverKey
                }.map { identityTable.mapToIdentity(it, database) }
        }
    }

    override fun findAllByServerAndStatus(
        serverKey: String,
        status: InstanceState,
    ): List<SchedulerRunnerDomain> {
        return ensureInTransaction(database) {
            identityTable.selectAll()
                .where {
                    (identityTable.serverKey eq serverKey) and
                            (identityTable.instanceState eq status)
                }.map { identityTable.mapToIdentity(it, database) }
        }
    }

    override fun countByServerAndStatus(
        serverKey: String,
        status: InstanceState,
    ): Long {
        return ensureInTransaction(database) {
            identityTable.selectAll()
                .where {
                    (identityTable.serverKey eq serverKey) and
                            (identityTable.instanceState eq status)
                }.count()
        }
    }

    override fun findByServerAndRunnerKeyWithHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): SchedulerRunnerDomain? =
        transaction(database) {
            identityTable.selectAll()
                .where {
                    (identityTable.serverKey eq serverKey) and
                            (identityTable.runnerKey eq runnerKey) and
                            (identityTable.runnerHost eq runnerHost)
                }.map { identityTable.mapToIdentity(it, database) }.firstOrNull()
        }

    override fun existsServerAndRunnerByKeyWithHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): Boolean =
        transaction(database) {
            identityTable.selectAll()
                .where {
                    (identityTable.serverKey eq serverKey) and
                            (identityTable.runnerKey eq runnerKey) and
                            (identityTable.runnerHost eq runnerHost)
                }.exist()
        }

    override fun existsServerAndRunnerByKeyAndHostAndStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        status: InstanceState,
    ): Boolean = transaction(database) {
        identityTable.selectAll()
            .where {
                (identityTable.serverKey eq serverKey) and
                        (identityTable.runnerKey eq runnerKey) and
                        (identityTable.runnerHost eq runnerHost) and
                        (identityTable.instanceState eq status)
            }.any()
    }

    override fun findServerOldestRunnerByHeartbeatAndStatus(
        serverKey: String,
        status: InstanceState,
    ): SchedulerRunnerDomain? =
        transaction(database) {
            identityTable.selectAll()
                .where {
                    (identityTable.serverKey eq serverKey) and
                            (identityTable.instanceState eq status)
                }.orderBy(identityTable.lastHeartbeatTime)
                .limit(1)
                .singleOrNull()?.let { identityTable.mapToIdentity(it, database) }
        }
}
