package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.tck.MutableClock
import org.h2.jdbcx.JdbcDataSource
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.time.Duration
import java.time.Instant
import javax.sql.DataSource

private var counter = 0

/** A fresh in-memory H2 database for one test, a clock the test moves, and a way to run plain SQL. */
internal class TestDatabase(val clock: MutableClock = MutableClock()) {
    val dataSource: DataSource = JdbcDataSource().apply {
        setURL("jdbc:h2:mem:unit${counter++};DB_CLOSE_DELAY=-1")
    }
    private val database = Database.connect(dataSource)

    val source = object : StoreClock {
        override fun now(): Instant = clock.instant()
    }

    fun store(config: ExposedStoreConfig = ExposedStoreConfig(schemaMode = SchemaMode.CREATE)) =
        ExposedStore(StoreParts(dataSource, config, source))

    /** Runs [sql] directly, for changes the store would not make (a damaged row, a dropped column). */
    fun sql(sql: String) {
        transaction(database) { exec(sql) }
    }

    /** The first column of the first row of [sql] as text. */
    fun scalar(sql: String): String? = transaction(database) {
        exec(sql) { rs -> if (rs.next()) rs.getString(1) else null }
    }

    fun job(key: String, handler: String = "h", at: Instant = clock.instant()) =
        NewJob("c", JobSpec(key, handler, Schedule.every(Duration.ofHours(1))), at)

    fun request(limit: Int = 10, handlers: Set<String> = setOf("h"), prefixes: Set<String> = emptySet()) = ClaimRequest(
        "c", "r1", handlers, prefixes, emptySet(), limit, Duration.ofSeconds(30),
    )
}
