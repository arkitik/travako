package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import java.math.BigDecimal
import java.time.Instant

private const val H2_SQL = "SELECT EXTRACT(EPOCH FROM CURRENT_TIMESTAMP(3))"
private const val POSTGRES_SQL = "SELECT EXTRACT(EPOCH FROM clock_timestamp())"

// Both operands are zone-less literals, so neither the session zone nor a repeated daylight saving hour can matter.
private const val MYSQL_SQL =
    "SELECT TIMESTAMPDIFF(MICROSECOND, TIMESTAMP '1970-01-01 00:00:00', UTC_TIMESTAMP(3)) / 1000000"
private const val ORACLE_SQL =
    "SELECT ((EXTRACT(DAY FROM i) * 24 + EXTRACT(HOUR FROM i)) * 60 + EXTRACT(MINUTE FROM i)) * 60 + " +
        "EXTRACT(SECOND FROM i) FROM (SELECT SYS_EXTRACT_UTC(SYSTIMESTAMP) - TIMESTAMP '1970-01-01 00:00:00' AS i " +
            "FROM DUAL)"
private const val SQLSERVER_SQL = "SELECT DATEDIFF_BIG(MILLISECOND, '1970-01-01T00:00:00', SYSUTCDATETIME()) / 1000.0"
private val MILLIS_PER_SECOND = BigDecimal(1000)

/** The query that returns the database time as epoch seconds for a dialect, or null for one that is not known. */
internal fun timeSql(dialect: String): String? = when (dialect.lowercase()) {
    "h2" -> H2_SQL
    "postgresql" -> POSTGRES_SQL
    "mysql", "mariadb" -> MYSQL_SQL
    "oracle" -> ORACLE_SQL
    "sqlserver" -> SQLSERVER_SQL
    else -> null
}

/** A [StoreFailure] that says which database cannot give its time. */
internal fun unsupportedClock(dialect: String) = StoreFailure(
    "the database '$dialect' has no known way to read its time; Travako supports H2, PostgreSQL, MySQL, MariaDB, " +
        "Oracle and SQL Server",
)

/**
 * Asks the database for its time as seconds since the epoch, with milliseconds. A number has no zone, so neither the
 * JVM zone nor the session zone can shift it (a zone-less `DATETIME` of MySQL would be read in the JVM zone). SQL
 * Server is covered by the same query shape but has no container in the tests.
 */
internal class DatabaseTime(
    private val tx: Transactions,
    private val queries: (String) -> String? = ::timeSql,
) {
    /** Fails at the start, with a [StoreFailure], when this database has no known way to give its time. */
    fun requireSupported() = tx.run { queries(currentDialect.name) ?: throw unsupportedClock(currentDialect.name) }

    fun read(): Instant = tx.run {
        val sql = queries(currentDialect.name) ?: throw unsupportedClock(currentDialect.name)
        val seconds = exec(sql) { rs ->
            check(rs.next()) { "the database returned no time" }
            rs.getBigDecimal(1)
        }
        val millis = checkNotNull(seconds) { "the database returned no time" }.multiply(MILLIS_PER_SECOND)
        Instant.ofEpochMilli(millis.toLong())
    }
}
