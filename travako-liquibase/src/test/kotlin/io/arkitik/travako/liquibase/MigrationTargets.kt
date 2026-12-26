package io.arkitik.travako.liquibase

import liquibase.Contexts
import liquibase.Liquibase
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.resource.ClassLoaderResourceAccessor
import org.h2.jdbcx.JdbcDataSource
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.testcontainers.DockerClientFactory
import org.testcontainers.containers.JdbcDatabaseContainer
import org.testcontainers.mysql.MySQLContainer
import org.testcontainers.oracle.OracleContainer
import org.testcontainers.postgresql.PostgreSQLContainer
import java.sql.Connection
import java.sql.DriverManager
import java.util.concurrent.atomic.AtomicInteger
import javax.sql.DataSource

internal const val MASTER = "db/changelog/travako/travako-changelog-master.xml"

/** A database the migration tests run on: a fresh empty database per test, and a way to run a changelog on it. */
internal interface MigrationTarget {
    val dialect: String

    /** Starts (or skips the test) and returns an empty database to use for one test. */
    fun fresh(): TestDatabase
}

internal class TestDatabase(
    val dialect: String,
    private val open: () -> Connection,
    private val clean: () -> Unit,
    val dataSource: DataSource? = null,
) {
    private val opened = mutableListOf<Connection>()

    fun connection(): Connection = open().also {
        it.autoCommit = false
        opened += it
    }

    /** Runs [changelog] with [params] on a new connection; Liquibase's own exception reaches the caller. */
    fun update(params: Map<String, String> = emptyMap(), changelog: String = MASTER) {
        val connection = connection()
        val database = DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(connection))
        Liquibase(changelog, ClassLoaderResourceAccessor(), database).use { liquibase ->
            params.forEach { (k, v) -> liquibase.changeLogParameters.set(k, v) }
            liquibase.update(Contexts())
        }
    }

    fun close() {
        opened.forEach { runCatching { it.rollback() } }
        opened.forEach { runCatching { it.close() } }
        clean()
    }
}

private val COUNTER = AtomicInteger()

/** H2 in memory, one database per test. */
internal object H2Target : MigrationTarget {
    override val dialect = "h2"

    override fun fresh(): TestDatabase {
        val url = "jdbc:h2:mem:migration${COUNTER.incrementAndGet()};DB_CLOSE_DELAY=-1"
        val source = JdbcDataSource().also {
            it.setURL(url)
            it.user = "sa"
        }
        val open = { DriverManager.getConnection(url, "sa", "") }
        val clean = { open().use { it.createStatement().execute("DROP ALL OBJECTS") }; Unit }
        return TestDatabase(dialect, open, clean, source)
    }
}

/**
 * A database shared by the tests of a JVM; every test starts from an empty schema. It is the database that
 * `TRAVAKO_TEST_<env>_URL` names when that is set (already running, never started or stopped here), else a container.
 */
internal class ContainerTarget(
    override val dialect: String,
    private val name: String,
    env: String,
    private val container: () -> JdbcDatabaseContainer<*>,
) : MigrationTarget {
    private val external = ExternalDatabase.of(env)
    private val started by lazy { container().also { it.start() } }
    private val url get() = external?.url ?: started.jdbcUrl
    private val user get() = external?.user ?: started.username
    private val password get() = external?.password ?: started.password

    override fun fresh(): TestDatabase {
        val mode = System.getProperty("travako.containers", "all")
        assumeTrue(mode != "skip", "$name skipped: -Dtravako.containers=skip")
        if (external == null) {
            assumeTrue(mode != "fast" || dialect == "postgresql", "$name skipped: -Dtravako.containers=fast")
            check(DockerClientFactory.instance().isDockerAvailable) { "Docker is not available, so $name cannot run" }
        }
        val db = TestDatabase(
            dialect,
            open = { DriverManager.getConnection(url, user, password) },
            clean = { dropAll() },
        )
        dropAll()
        return db
    }

    private fun dropAll() {
        DriverManager.getConnection(url, user, password).use { c ->
            if (dialect == "mysql") c.createStatement().use { it.execute("SET FOREIGN_KEY_CHECKS=0") }
            tables(c).forEach { table ->
                runCatching { c.createStatement().use { it.execute(dropSql(table)) } }
            }
        }
    }

    private fun dropSql(table: String) = when (dialect) {
        "oracle" -> "DROP TABLE \"$table\" CASCADE CONSTRAINTS PURGE"
        "postgresql" -> "DROP TABLE \"$table\" CASCADE"
        else -> "DROP TABLE `$table`"
    }

    private fun tables(c: Connection): List<String> {
        val query = when (dialect) {
            "oracle" -> "SELECT table_name FROM user_tables"
            "mysql" -> "SELECT table_name FROM information_schema.tables WHERE table_schema = database()"
            else -> "SELECT table_name FROM information_schema.tables WHERE table_schema = current_schema()"
        }
        return c.createStatement().use { st ->
            st.executeQuery(query).use { rs -> generateSequence { if (rs.next()) rs.getString(1) else null }.toList() }
        }
    }
}

internal val POSTGRES = ContainerTarget("postgresql", "PostgreSQL", "POSTGRES") {
    PostgreSQLContainer("postgres:16-alpine")
}
internal val MYSQL = ContainerTarget("mysql", "MySQL", "MYSQL") { MySQLContainer("mysql:8.4") }
internal val ORACLE = ContainerTarget("oracle", "Oracle", "ORACLE") {
    OracleContainer("gvenzl/oracle-free:slim-faststart")
}
