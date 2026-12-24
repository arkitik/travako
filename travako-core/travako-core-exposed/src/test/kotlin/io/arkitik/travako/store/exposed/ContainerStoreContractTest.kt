package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.tck.MutableClock
import io.arkitik.travako.store.tck.TravakoStoreContract
import java.time.Instant

/**
 * The shared contract suite against the database store on a real database in a container. The test is skipped, with a
 * message, when Docker is not available.
 */
// Abstract so that JUnit runs only the per-database subclasses, which supply the container.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ContainerStoreContractTest(
    private val database: SharedDatabase,
    private val strategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) : TravakoStoreContract() {
    override fun newStore(clock: MutableClock): TravakoStore {
        database.require()
        database.clear()
        return build(clock)
    }

    override fun callerStores(store: TravakoStore): List<TravakoStore> = List(CALLERS) { build(clock) }

    private val config get() = ExposedStoreConfig(schemaMode = SchemaMode.CREATE, claimStrategy = strategy)

    private fun build(clock: MutableClock) = ExposedStore(
        StoreParts(database.dataSource, config, source(clock)),
    )

    private fun source(clock: MutableClock) = object : StoreClock {
        override fun now(): Instant = clock.instant()
    }

    private companion object {
        const val CALLERS = 4
    }
}
