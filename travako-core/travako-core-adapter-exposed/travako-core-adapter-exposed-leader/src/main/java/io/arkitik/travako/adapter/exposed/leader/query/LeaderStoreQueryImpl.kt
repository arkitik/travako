package io.arkitik.travako.adapter.exposed.leader.query

import io.arkitik.radix.adapter.exposed.query.ExposedStoreQuery
import io.arkitik.travako.core.domain.leader.LeaderDomain
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.entity.exposed.leader.TravakoLeaderTable
import io.arkitik.travako.store.leader.query.LeaderStoreQuery
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.less
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 28 12:54 AM, **Tue, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class LeaderStoreQueryImpl(
    database: Database?,
    identityTable: TravakoLeaderTable,
) : ExposedStoreQuery<String, LeaderDomain, TravakoLeaderTable>(
    identityTable = identityTable,
    database = database
), LeaderStoreQuery {
    override fun findByServer(serverKey: String): LeaderDomain? =
        transaction(database) {
            identityTable.selectAll()
                .where {
                    identityTable.serverKey eq serverKey
                }.limit(1)
                .singleOrNull()?.let { identityTable.mapToIdentity(it, database) }
        }

    override fun existsByServer(serverKey: String): Boolean =
        transaction(database) {
            identityTable.selectAll()
                .where {
                    identityTable.serverKey eq serverKey
                }.exist()
        }

    override fun existsByServerAndRunnerAndBefore(
        serverKey: String,
        runner: SchedulerRunnerDomain,
        beforeDate: LocalDateTime,
    ): Boolean = transaction(database) {
        identityTable.selectAll()
            .where {
                (identityTable.serverKey eq serverKey)
                    .and(identityTable.runner eq runner.uuid)
                    .and(identityTable.lastModifiedDate less beforeDate)
            }.exist()
    }
}
