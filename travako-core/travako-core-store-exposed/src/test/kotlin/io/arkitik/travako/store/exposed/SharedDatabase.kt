package io.arkitik.travako.store.exposed

import com.zaxxer.hikari.HikariConfig
import com.zaxxer.hikari.HikariDataSource
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.JdbcDatabaseContainer
import java.sql.Connection
import java.sql.DriverManager
import javax.sql.DataSource

private const val POOL_SIZE = 12

/** Where a database is and who connects: from a container, or from the environment (see [ExternalDatabase]). */
internal class Endpoint(val url: String, val user: String, val password: String, val adminPassword: String?)

/** A database product the tests know: its name in messages and the middle part of its `TRAVAKO_TEST_..._URL`. */
internal enum class Product(val label: String, val env: String) {
    POSTGRESQL("PostgreSQL", "POSTGRES"),
    MYSQL("MySQL", "MYSQL"),
    ORACLE("Oracle", "ORACLE"),
}

/**
 * One database shared by all tests of a JVM, with a connection pool, so that the race test's callers do not open a
 * connection per statement. It is the database that `TRAVAKO_TEST_<env>_URL` names when that is set (already running:
 * never started, stopped or removed here), else a container (started on first use, removed by Testcontainers at
 * exit). A [slow] container is not run with `-Dtravako.containers=fast`. [afterStart] prepares the database once per
 * JVM, idempotently, since an external database keeps what an earlier or interrupted run left.
 */
internal class SharedDatabase(
    product: Product,
    private val slow: Boolean = false,
    private val afterStart: (Endpoint) -> Unit = {},
    private val container: () -> JdbcDatabaseContainer<*>,
) : TestTarget {
    override val name: String = product.label
    private val external = ExternalDatabase.of(product.env)
    private val started by lazy {
        val endpoint = external?.let { Endpoint(it.url, it.user, it.password, it.adminPassword) }
            ?: container().also { it.start() }.let { Endpoint(it.jdbcUrl, it.username, it.password, it.password) }
        endpoint.also(afterStart)
    }

    override val dataSource: DataSource by lazy {
        HikariDataSource(
            HikariConfig().apply {
                jdbcUrl = started.url
                username = started.user
                password = started.password
                maximumPoolSize = POOL_SIZE
            },
        )
    }

    // The test user of MySQL may not create users: its root does (a container's root has the same password).
    private fun adminLogin(): Pair<String, String> =
        if (name == "MySQL") "root" to (started.adminPassword ?: started.password) else started.user to started.password

    override fun withoutGrants(): DataSource? {
        val (drop, create) = when (name) {
            "PostgreSQL" -> "DROP USER IF EXISTS limited" to "CREATE USER limited PASSWORD 'limited'"
            "MySQL" -> "DROP USER IF EXISTS 'limited'@'%'" to "CREATE USER 'limited'@'%' IDENTIFIED BY 'limited'"
            else -> return null
        }
        val (admin, secret) = adminLogin()
        DriverManager.getConnection(started.url, admin, secret).use { c ->
            c.createStatement().use { st -> listOf(drop, create).forEach { st.execute(it) } }
        }
        return object : DataSource by dataSource {
            override fun getConnection(): Connection =
                DriverManager.getConnection(started.url, "limited", "limited")
        }
    }

    /** A pool-free data source for another database user of the same container (see [OracleUsers]). */
    fun dataSourceFor(user: String, secret: String): DataSource = object : DataSource by dataSource {
        override fun getConnection(): Connection = DriverManager.getConnection(started.url, user, secret)
    }

    /** The same user without the pool, for a test that changes its session: a pooled one would reach other tests. */
    fun unpooled(): DataSource = dataSourceFor(started.user, started.password)

    /** Skips, or fails when Docker is missing, as `-Dtravako.containers` says (see [Containers]). */
    fun require() {
        if (external == null) {
            Containers.gate(name, slow) { DockerClientFactory.instance().isDockerAvailable }
        } else {
            Containers.gate(name, slow = false) { true }
        }
    }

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
