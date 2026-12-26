package io.arkitik.travako.store.tck

import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore

/** Runs the whole store contract against the reference in-memory store. */
internal class InMemoryStoreContractTest : TravakoStoreContract() {
    override fun newStore(clock: MutableClock): TravakoStore = InMemoryStore(clock)
}
