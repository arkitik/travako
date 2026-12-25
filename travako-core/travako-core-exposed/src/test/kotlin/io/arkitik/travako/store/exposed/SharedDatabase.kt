package io.arkitik.travako.store.exposed

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.JdbcDatabaseContainer
import java.sql.Connection
import java.sql.DriverManager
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
    private val afterStart: (JdbcDatabaseContainer<*>) -> Unit = {},
    private val container: () -> JdbcDatabaseContainer<*>,
) : TestTarget {
    private val started by lazy { container().also { it.start() }.also(afterStart) }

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

    override fun withoutGrants(): DataSource? {
        val (drop, create) = when (name) {
            "PostgreSQL" -> "DROP USER IF EXISTS limited" to "CREATE USER limited PASSWORD 'limited'"
            "MySQL" -> "DROP USER IF EXISTS 'limited'@'%'" to "CREATE USER 'limited'@'%' IDENTIFIED BY 'limited'"
            else -> return null
        }
        // The test user of the MySQL container may not create users; its root has the same password.
        val admin = if (name == "MySQL") "root" else started.username
        DriverManager.getConnection(started.jdbcUrl, admin, started.password).use { c ->
            c.createStatement().use { st -> listOf(drop, create).forEach { st.execute(it) } }
        }
        return object : DataSource by dataSource {
            override fun getConnection(): Connection =
                DriverManager.getConnection(started.jdbcUrl, "limited", "limited")
        }
    }

    /** A pool-free data source for another database user of the same container (see [OracleUsers]). */
    fun dataSourceFor(user: String, secret: String): DataSource = object : DataSource by dataSource {
        override fun getConnection(): Connection = DriverManager.getConnection(started.jdbcUrl, user, secret)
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
