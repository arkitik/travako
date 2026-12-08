package io.arkitik.travako.adapter.runner.query

import io.arkitik.radix.adapter.shared.query.StoreQueryImpl
import io.arkitik.travako.adapter.runner.repository.TravakoSchedulerRunnerRepository
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.entity.runner.TravakoSchedulerRunner
import io.arkitik.travako.store.runner.query.SchedulerRunnerStoreQuery

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:19 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class SchedulerRunnerStoreQueryImpl(
    private val travakoSchedulerRunnerRepository: TravakoSchedulerRunnerRepository,
) : StoreQueryImpl<String, SchedulerRunnerDomain, TravakoSchedulerRunner>(travakoSchedulerRunnerRepository),
    SchedulerRunnerStoreQuery {

    override fun findByServerAndRunnerKeyWithHost(serverKey: String, runnerKey: String, runnerHost: String) =
        travakoSchedulerRunnerRepository.findByServerKeyAndRunnerKeyAndRunnerHost(
            serverKey = serverKey,
            runnerKey = runnerKey,
            runnerHost = runnerHost,
        )

    override fun existsServerAndRunnerByKeyWithHost(serverKey: String, runnerKey: String, runnerHost: String) =
        travakoSchedulerRunnerRepository.existsByServerKeyAndRunnerKeyAndRunnerHost(
            runnerKey = runnerKey,
            serverKey = serverKey,
            runnerHost = runnerHost,
        )

    override fun existsServerAndRunnerByKeyAndHostAndStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        status: InstanceState,
    ) = travakoSchedulerRunnerRepository.existsByServerKeyAndRunnerKeyAndRunnerHostAndInstanceState(
        serverKey = serverKey,
        runnerKey = runnerKey,
        runnerHost = runnerHost,
        instanceState = status
    )

    override fun findServerOldestRunnerByHeartbeatAndStatus(serverKey: String, status: InstanceState) =
        travakoSchedulerRunnerRepository.findTopByServerKeyAndInstanceStateOrderByLastHeartbeatTimeAsc(
            serverKey = serverKey,
            instanceState = status
        )

    override fun findAllByServer(
        serverKey: String,
    ) = travakoSchedulerRunnerRepository.findAllByServerKey(
        serverKey = serverKey
    )

    override fun findAllByServerAndStatus(serverKey: String, status: InstanceState) =
        travakoSchedulerRunnerRepository.findAllByServerKeyAndInstanceState(serverKey, status)

    override fun countByServerAndStatus(
        serverKey: String,
        status: InstanceState,
    ) = travakoSchedulerRunnerRepository.countByServerKeyAndInstanceState(serverKey, status)
}
