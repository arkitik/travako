package io.arkitik.travako.store.exposed

import org.h2.jdbcx.JdbcDataSource
import org.junit.jupiter.api.Assumptions.abort
import kotlin.test.fail
import javax.sql.DataSource

private fun java.sql.ResultSet.firstColumn(): String? = use { if (next()) getString(1) else null }

/** One database a scenario runs on: H2 or a container. [dataSource] is valid after [reset], which empties it. */
internal interface TestTarget {
    val name: String
    val dataSource: DataSource

    /** Drops every Travako table, whatever its prefix, so that the next test starts on an empty database. */
    fun reset()

    /** The first column of the first row of [sql] as text, run on a plain connection. */
    fun scalar(sql: String): String? = dataSource.connection.use { c ->
        c.createStatement().use { it.executeQuery(sql).firstColumn() }
    }

    /** Runs [sql] on a plain connection, for changes the store would not make (a damaged row, a dropped column). */
    fun sql(sql: String) {
        dataSource.connection.use { c -> c.createStatement().use { it.execute(sql) } }
    }

    /** A database user who has no privilege on the tables, or null where the target cannot make one. */
    fun withoutGrants(): DataSource? = null

    /** Names of the Travako tables that exist now, as the database stores them (case differs by database). */
    fun existingTables(): List<String> = dataSource.connection.use { c ->
        c.metaData.getTables(c.catalog, c.schema, "%", arrayOf("TABLE")).use { rs ->
            buildList { while (rs.next()) add(rs.getString("TABLE_NAME")) }
        }.filter { "TRAVAKO_" in it.uppercase() }
    }

    /** The same names in upper case, for comparing. */
    fun travakoTables(): List<String> = existingTables().map { it.uppercase() }

    fun dropTravakoTables() {
        existingTables().forEach { table -> runCatching { sql("DROP TABLE $table") } }
    }
}

/** A fresh in-memory H2 database per reset. */
internal class H2Target : TestTarget {
    override val name = "H2"
    override lateinit var dataSource: DataSource

    override fun reset() {
        dataSource = JdbcDataSource().apply { setURL("jdbc:h2:mem:scenario${counter++};DB_CLOSE_DELAY=-1") }
    }

    private companion object {
        var counter = 0
    }
}

/**
 * What a build without Docker does is decided by `-Dtravako.containers`: `all` (the default) runs every container and
 * fails loudly when Docker is missing; `fast` runs PostgreSQL only and skips the slow databases, saying so; `skip`
 * runs no container. A skipped container is reported as skipped with the reason, never as passed.
 */
internal object Containers {
    private val mode: String = System.getProperty("travako.containers", "all")

    /** Called before a container test: skips on request, fails when Docker is needed and missing. */
    fun gate(name: String, slow: Boolean, dockerAvailable: () -> Boolean) {
        if (mode == "skip") skipped(name, "-Dtravako.containers=skip")
        if (mode == "fast" && slow) skipped(name, "-Dtravako.containers=fast skips slow databases; use -Pnightly")
        if (!dockerAvailable()) {
            fail("Docker is not available, so $name cannot run. Start Docker, or choose -Dtravako.containers=skip.")
        }
    }

    private fun skipped(name: String, why: String): Nothing {
        System.err.println("TRAVAKO: container tests for $name are SKIPPED ($why)")
        abort<Unit>("$name skipped: $why")
        error("unreachable")
    }
}
