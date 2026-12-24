package io.arkitik.travako.store.tck

import io.arkitik.travako.store.TravakoStore

/** Runs the whole store contract against the reference in-memory store. */
class InMemoryStoreContractTest : TravakoStoreContract() {
    override fun newStore(clock: MutableClock): TravakoStore = InMemoryStore(clock)
}
