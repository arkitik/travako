package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.core.vendors.OracleDialect
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import java.math.BigDecimal
import java.time.Instant

private const val H2_SQL = "SELECT EXTRACT(EPOCH FROM CURRENT_TIMESTAMP(3))"
private const val POSTGRES_SQL = "SELECT EXTRACT(EPOCH FROM clock_timestamp())"
private const val MYSQL_SQL = "SELECT UNIX_TIMESTAMP(NOW(3))"
private const val ORACLE_SQL =
    "SELECT ((EXTRACT(DAY FROM i) * 24 + EXTRACT(HOUR FROM i)) * 60 + EXTRACT(MINUTE FROM i)) * 60 + " +
        "EXTRACT(SECOND FROM i) FROM (SELECT SYS_EXTRACT_UTC(SYSTIMESTAMP) - TIMESTAMP '1970-01-01 00:00:00' AS i " +
        "FROM DUAL)"
private val MILLIS_PER_SECOND = BigDecimal(1000)

/**
 * Asks the database for its time as seconds since the epoch, with milliseconds. A number has no zone, so neither the
 * JVM zone nor the session zone can shift it (a zone-less `DATETIME` of MySQL would be read in the JVM zone).
 */
internal class DatabaseTime(private val tx: Transactions) {
    fun read(): Instant = tx.run {
        val seconds = exec(sql()) { rs ->
            check(rs.next()) { "the database returned no time" }
            rs.getBigDecimal(1)
        }
        val millis = checkNotNull(seconds) { "the database returned no time" }.multiply(MILLIS_PER_SECOND)
        Instant.ofEpochMilli(millis.toLong())
    }

    private fun JdbcTransaction.sql(): String = when (currentDialect) {
        is H2Dialect -> H2_SQL
        is PostgreSQLDialect -> POSTGRES_SQL
        is MysqlDialect -> MYSQL_SQL
        is OracleDialect -> ORACLE_SQL
        else -> error("the database ${currentDialect.name} has no known way to read its time; use a supported database")
    }
}
