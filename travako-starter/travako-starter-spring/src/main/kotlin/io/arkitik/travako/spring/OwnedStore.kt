package io.arkitik.travako.spring

import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.exposed.ExposedStore
import io.arkitik.travako.store.exposed.ExposedStoreConfig

/** The default store together with the pool the starter made for it; closing the store closes that pool. */
internal class OwnedStore(
    store: TravakoStore,
    val pool: AutoCloseable?,
) : TravakoStore by store, AutoCloseable {
    override fun close() {
        pool?.close()
    }
}

/**
 * Opens the Exposed store on [source]. A store that cannot start (for example schema-mode validate) must not leave
 * the pool made for it open, so the pool is closed again unless the store was built.
 */
internal fun openStore(source: StoreSource, config: ExposedStoreConfig): TravakoStore {
    var opened = false
    try {
        val store = OwnedStore(ExposedStore(source.dataSource, config), source.ownedPool)
        opened = true
        return store
    } finally {
        if (!opened) {
            source.ownedPool?.close()
        }
    }
}
