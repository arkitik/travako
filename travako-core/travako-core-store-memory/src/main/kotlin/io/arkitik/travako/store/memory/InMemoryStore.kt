package io.arkitik.travako.store.memory

import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.TravakoStore
import java.time.Clock

/**
 * The reference [TravakoStore]: everything in memory behind one lock. Time comes from the [Clock] (a test clock in
 * tests, [Clock.systemUTC] otherwise).
 */
public class InMemoryStore private constructor(state: InMemoryState) :
    TravakoStore,
    StoreClock by state,
    JobStore by InMemoryJobStore(state),
    ClaimStore by InMemoryClaimStore(state),
    RunnerStore by InMemoryRunnerStore(state),
    MaintenanceStore by InMemoryMaintenanceStore(state) {
    @JvmOverloads
    public constructor(clock: Clock = Clock.systemUTC()) : this(InMemoryState(clock))
}
