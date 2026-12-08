package io.arkitik.travako.store.leader.creator

import io.arkitik.radix.develop.store.creator.StoreIdentityCreator
import io.arkitik.travako.core.domain.leader.LeaderDomain
import io.arkitik.travako.core.domain.runner.SchedulerRunnerDomain

/**
 * Created By [*Ibrahim Al-Tamimi *](https://www.linkedin.com/in/iloom/)
 * Created At 28 12:40 AM, **Tue, December 2021**
 * Project *travako* [arkitik.io](https://arkitik.io)
 */
interface LeaderCreator : StoreIdentityCreator<String, LeaderDomain> {
    fun String.serverKey(): LeaderCreator
    fun SchedulerRunnerDomain.runner(): LeaderCreator
}
