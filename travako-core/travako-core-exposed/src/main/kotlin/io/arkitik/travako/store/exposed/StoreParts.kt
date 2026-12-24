package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.jdbc.Database
import javax.sql.DataSource

/**
 * The roles of one [ExposedStore], built over one `DataSource`. The schema mode is applied here, once, so that a
 * missing table fails the start and not the first job. [clock] replaces the database clock in tests only.
 */
internal class StoreParts(dataSource: DataSource, config: ExposedStoreConfig, clock: StoreClock? = null) {
    private val database = Database.connect(dataSource)
    private val tx = Transactions(database)
    private val tables = Tables(config.tablePrefix)
    private val damaged = DamagedRows()
    private val mapper = JobRowMapper(tables.jobs, damaged)
    private val query = ClaimQuery(tables.jobs, damaged)

    val clock: StoreClock = clock ?: DbClock(read = DatabaseTime(tx)::read)
    val jobs = ExposedJobStore(tx, tables.jobs, mapper, this.clock)
    val claims = ExposedClaimStore(tx, tables, this.clock, winner(config))
    val runners = ExposedRunnerStore(tx, tables, this.clock)
    val maintenance = ExposedMaintenanceStore(tx, tables, this.clock)

    private fun winner(config: ExposedStoreConfig): ClaimWinner = when (config.claimStrategy) {
        ClaimStrategy.PORTABLE -> PortableWinner(tx, tables.jobs, mapper, query)
        ClaimStrategy.SKIP_LOCKED -> SkipLockedWinner(tx, tables.jobs, mapper, query).also { it.requireSupport() }
    }

    init {
        SchemaCheck(tx, tables).apply(config.schemaMode)
    }
}
