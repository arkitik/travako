package io.arkitik.travako.adapter.runner.repository

import io.arkitik.radix.adapter.shared.repository.RadixRepository
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.entity.runner.TravakoSchedulerRunner

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:17 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface TravakoSchedulerRunnerRepository : RadixRepository<String, TravakoSchedulerRunner> {
    fun findByServerKeyAndRunnerKeyAndRunnerHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): TravakoSchedulerRunner?

    fun existsByServerKeyAndRunnerKeyAndRunnerHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): Boolean

    fun existsByServerKeyAndRunnerKeyAndRunnerHostAndInstanceState(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        instanceState: InstanceState,
    ): Boolean

    fun findTopByServerKeyAndInstanceStateOrderByLastHeartbeatTimeAsc(
        serverKey: String,
        instanceState: InstanceState,
    ): TravakoSchedulerRunner?

    fun findAllByServerKey(
        serverKey: String,
    ): List<TravakoSchedulerRunner>

    fun findAllByServerKeyAndInstanceState(
        serverKey: String,
        instanceState: InstanceState,
    ): List<TravakoSchedulerRunner>

    fun countByServerKeyAndInstanceState(
        serverKey: String,
        instanceState: InstanceState,
    ): Long

    fun deleteAllByServerKeyAndInstanceState(
        serverKey: String,
        instanceState: InstanceState,
    )
}
