package io.arkitik.travako.adapter.leader.repository

import io.arkitik.radix.adapter.shared.repository.RadixRepository
import io.arkitik.travako.entity.leader.TravakoLeader
import io.arkitik.travako.entity.runner.TravakoSchedulerRunner
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 28 12:52 AM, **Tue, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface TravakoLeaderRepository : RadixRepository<String, TravakoLeader> {
    fun findByServerKey(serverKey: String): TravakoLeader?
    fun existsByServerKey(serverKey: String): Boolean

    fun existsByServerKeyAndRunnerAndLastModifiedDateBefore(
        serverKey: String,
        runner: TravakoSchedulerRunner,
        lastModifiedDate: LocalDateTime,
    ): Boolean
}
