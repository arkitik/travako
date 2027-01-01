package io.arkitik.travako.store.tck

import io.arkitik.travako.store.TravakoStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Nested
import org.junit.jupiter.api.Test
import java.time.Duration

/**
 * The whole store contract: one nested class per role contract, plus the clock rule. A store test extends this and
 * supplies [newStore] (contracts/store-spi.md).
 */
abstract class TravakoStoreContract : StoreContract() {
    @Test
    fun `now follows the clock the store was given`() {
        assertEquals(clock.instant(), store.now())
        clock.advance(Duration.ofMinutes(7))
        assertEquals(clock.instant(), store.now())
    }

    private fun create(clock: MutableClock): TravakoStore = newStore(clock)

    @Nested
    inner class Jobs : JobStoreContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Names : NameContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class JobChanges : JobChangeContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class JobChangeRaces : JobChangeRaceContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class SpecUpdates : JobSpecUpdateContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class JobStates : JobStateContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Claims : ClaimStoreContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class ClaimFilters : ClaimFilterContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Runners : RunnerStoreContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Maintenance : MaintenanceStoreContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Races : ClaimRaceContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)

        override fun callerStores(store: TravakoStore): List<TravakoStore> =
            this@TravakoStoreContract.callerStores(store)
    }

    /** Override when a store's instances are separate objects over one backing; see [ClaimRaceContract]. */
    open fun callerStores(store: TravakoStore): List<TravakoStore> = listOf(store)

    @Nested
    inner class Completion : CompleteContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class RecreatedJobs : RecreatedJobContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Reschedules : RescheduleContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class PauseReleases : PauseReleaseContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }

    @Nested
    inner class Interruptions : InterruptedContract() {
        override fun newStore(clock: MutableClock): TravakoStore = create(clock)
    }
}
