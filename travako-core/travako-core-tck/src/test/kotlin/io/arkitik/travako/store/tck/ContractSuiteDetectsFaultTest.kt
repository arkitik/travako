package io.arkitik.travako.store.tck

import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import org.junit.jupiter.api.Assertions.assertDoesNotThrow
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test

/** SC-006: the contract suite itself fails a store whose claim can be won twice. */
internal class ContractSuiteDetectsFaultTest {
    private class RaceOnFaultyStore : ClaimRaceContract() {
        override fun newStore(clock: MutableClock): TravakoStore = FaultyClaimStore(InMemoryStore(clock))
    }

    private class RaceOnGoodStore : ClaimRaceContract() {
        override fun newStore(clock: MutableClock): TravakoStore = InMemoryStore(clock)
    }

    @Test
    fun `the claim race contract fails against a store that lets a claim be won twice`() {
        val contract = RaceOnFaultyStore().also { it.createStore() }
        assertThrows(AssertionError::class.java) {
            contract.`every due job is claimed exactly once by eight racing callers`()
        }
    }

    @Test
    fun `the same contract passes against the reference store`() {
        val contract = RaceOnGoodStore().also { it.createStore() }
        assertDoesNotThrow { contract.`every due job is claimed exactly once by eight racing callers`() }
    }
}
