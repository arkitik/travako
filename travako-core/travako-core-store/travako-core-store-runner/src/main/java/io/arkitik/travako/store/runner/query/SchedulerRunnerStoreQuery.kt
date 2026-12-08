package io.arkitik.travako.store.runner.query

import io.arkitik.radix.develop.store.query.StoreQuery
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain
import io.arkitik.travako.core.domain.runner.embedded.InstanceState

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:14 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface SchedulerRunnerStoreQuery : StoreQuery<String, SchedulerRunnerDomain> {
    fun findByServerAndRunnerKeyWithHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): SchedulerRunnerDomain?

    fun existsServerAndRunnerByKeyWithHost(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
    ): Boolean

    fun existsServerAndRunnerByKeyAndHostAndStatus(
        serverKey: String,
        runnerKey: String,
        runnerHost: String,
        status: InstanceState,
    ): Boolean

    fun findServerOldestRunnerByHeartbeatAndStatus(
        serverKey: String,
        status: InstanceState,
    ): SchedulerRunnerDomain?

    fun findAllByServer(
        serverKey: String,
    ): List<SchedulerRunnerDomain>

    fun findAllByServerAndStatus(
        serverKey: String,
        status: InstanceState,
    ): List<SchedulerRunnerDomain>

    fun countByServerAndStatus(
        serverKey: String,
        status: InstanceState,
    ): Long
}
