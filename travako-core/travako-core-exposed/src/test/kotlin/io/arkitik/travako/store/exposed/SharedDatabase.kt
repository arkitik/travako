package io.arkitik.travako.store.exposed

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.JdbcDatabaseContainer
import javax.sql.DataSource

private const val POOL_SIZE = 12

/**
 * One container database shared by all tests of a JVM (started on first use, removed by Testcontainers at exit) with a
 * connection pool, so that the race test's callers do not open a connection per statement. A [slow] database is not
 * run with `-Dtravako.containers=fast`.
 */
internal class SharedDatabase(
    override val name: String,
    private val slow: Boolean = false,
    private val container: () -> JdbcDatabaseContainer<*>,
) : TestTarget {
    private val started by lazy { container().also { it.start() } }

    override val dataSource: DataSource by lazy {
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = started.jdbcUrl
                username = started.username
                password = started.password
                maximumPoolSize = POOL_SIZE
            },
        )
    }

    /** Skips, or fails when Docker is missing, as `-Dtravako.containers` says (see [Containers]). */
    fun require() = Containers.gate(name, slow) { DockerClientFactory.instance().isDockerAvailable }

    override fun reset() {
        require()
        dropTravakoTables()
    }

    /** Empties both tables between tests; a table that does not exist yet is fine (the store creates it). */
    fun clear(prefix: String = "") {
        require()
        dataSource.connection.use { connection ->
            listOf("travako_job", "travako_runner").forEach { table ->
                runCatching { connection.createStatement().use { it.execute("DELETE FROM $prefix$table") } }
            }
        }
    }
}
