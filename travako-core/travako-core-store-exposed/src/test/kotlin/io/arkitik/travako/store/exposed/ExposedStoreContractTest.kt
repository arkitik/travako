package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.tck.MutableClock
import io.arkitik.travako.store.tck.TravakoStoreContract
import org.h2.jdbcx.JdbcDataSource
import java.time.Instant
import javax.sql.DataSource

private var databases = 0

/** The shared contract suite against the database store on H2: the same rules as the in-memory store. */
internal class ExposedStoreContractTest : TravakoStoreContract() {
    private lateinit var dataSource: DataSource

    override fun newStore(clock: MutableClock): TravakoStore {
        dataSource = JdbcDataSource().apply {
            setURL("jdbc:h2:mem:contract${databases++};DB_CLOSE_DELAY=-1")
        }
        return ExposedStore(StoreParts(dataSource, ExposedStoreConfig(schemaMode = SchemaMode.CREATE), source(clock)))
    }

    override fun callerStores(store: TravakoStore): List<TravakoStore> =
        List(CALLERS) { ExposedStore(StoreParts(dataSource, ExposedStoreConfig(), source(clock))) }

    private fun source(clock: MutableClock) = object : StoreClock {
        override fun now(): Instant = clock.instant()
    }

    private companion object {
        const val CALLERS = 4
    }
}
