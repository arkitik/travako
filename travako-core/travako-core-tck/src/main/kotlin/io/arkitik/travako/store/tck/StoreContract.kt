package io.arkitik.travako.store.tck

import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.TravakoStore
import org.junit.jupiter.api.BeforeEach

/**
 * Base of every contract class. A store under test is created per test from a [MutableClock]; it must read time
 * from that clock, so that tests can move time without sleeping (contracts/store-spi.md, rule 9).
 */
abstract class StoreContract {
    protected lateinit var clock: MutableClock
    protected lateinit var store: TravakoStore

    /** Creates an empty store that reads time from [clock]. */
    abstract fun newStore(clock: MutableClock): TravakoStore

    @BeforeEach
    fun createStore() {
        clock = MutableClock()
        store = newStore(clock)
    }

    /** Claims with [request] and returns the claims; fails the test if the store returns none. */
    protected fun claimed(request: ClaimRequest = BASE_REQUEST): List<Claim> =
        store.claimDue(request).claims.also { check(it.isNotEmpty()) { "expected a claim" } }
}
