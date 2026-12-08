package io.arkitik.travako.operation.runner.operation

import io.arkitik.radix.develop.operation.ext.operationBuilder
import io.arkitik.radix.develop.operation.ext.runOperation
import io.arkitik.radix.develop.store.storeUpdaterWithUpdate
import io.arkitik.travako.core.domain.runner.embedded.InstanceState
import io.arkitik.travako.operation.runner.roles.CheckRegisteredRole
import io.arkitik.travako.sdk.domain.runner.SchedulerRunnerDomainSdk
import io.arkitik.travako.sdk.domain.runner.dto.RunnerDomainDto
import io.arkitik.travako.sdk.runner.dto.RunnerKeyDto
import io.arkitik.travako.store.runner.SchedulerRunnerStore
import java.time.LocalDateTime

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 25 8:28 PM, **Sat, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
class ChangeRunnerStateToUpOperationProvider(
    private val schedulerRunnerStore: SchedulerRunnerStore,
    private val schedulerRunnerDomainSdk: SchedulerRunnerDomainSdk,
) {

    val changeRunnerStateToUp = operationBuilder<RunnerKeyDto, Unit> {
        install(CheckRegisteredRole(schedulerRunnerStore.storeQuery))
        mainOperation {
            val schedulerRunner = schedulerRunnerDomainSdk.fetchSchedulerRunner
                .runOperation(
                    RunnerDomainDto(
                        serverKey = serverKey,
                        runnerKey = runnerKey,
                        runnerHost = runnerHost
                    )
                )
            with(schedulerRunnerStore) {
                storeUpdaterWithUpdate(schedulerRunner.identityUpdater()) {
                    InstanceState.UP.instanceState()
                    LocalDateTime.now().lastHeartbeatTime()
                    update()
                }
            }
        }
    }

}
