package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.DatabaseConfig
import org.jetbrains.exposed.v1.jdbc.Database
import javax.sql.DataSource

/**
 * The roles of one [ExposedStore], built over one `DataSource`. The schema mode is applied here, once, so that a
 * missing table fails the start and not the first job. Exposed's own retry of a failed transaction is off
 * (`defaultMaxAttempts = 1`): replaying a claim, a completion or a registration that did commit would answer "lost".
 * [clock] replaces the database clock in tests only; [timeQueries] is how a test makes a database "unknown".
 */
internal class StoreParts(
    dataSource: DataSource,
    config: ExposedStoreConfig,
    clock: StoreClock? = null,
    private val timeQueries: (String) -> String? = ::timeSql,
) {
    private val database = Database.connect(dataSource, databaseConfig = DatabaseConfig { defaultMaxAttempts = 1 })
    private val tx = Transactions(database)
    private val tables = Tables(config.tablePrefix)
    /** The quarantine of unreadable rows, shared by every role of this store. */
    val damaged = DamagedRows()
    private val mapper = JobRowMapper(tables.jobs, damaged)
    private val query = ClaimQuery(tables.jobs, damaged)

    val clock: StoreClock = clock ?: databaseClock()
    val jobs = ExposedJobStore(tx, tables.jobs, mapper, this.clock)
    val claims = ExposedClaimStore(tx, mapper, this.clock, winner(config))
    val runners = ExposedRunnerStore(tx, tables, this.clock)
    val maintenance = ExposedMaintenanceStore(tx, tables, this.clock)

    /** The clock of the database; a database that cannot give its time is refused here, at the start. */
    private fun databaseClock(): StoreClock {
        val time = DatabaseTime(tx, timeQueries)
        time.requireSupported()
        return DbClock(read = time::read)
    }

    private fun winner(config: ExposedStoreConfig): ClaimWinner = when (config.claimStrategy) {
        ClaimStrategy.PORTABLE -> PortableWinner(tx, tables.jobs, mapper, query)
        ClaimStrategy.SKIP_LOCKED -> SkipLockedWinner(tx, tables.jobs, mapper, query).also { it.requireSupport() }
    }

    init {
        SchemaCheck(tx, tables).apply(config.schemaMode)
    }
}
