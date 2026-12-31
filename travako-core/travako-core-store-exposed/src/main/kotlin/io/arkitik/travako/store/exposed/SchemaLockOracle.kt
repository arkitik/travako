package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import java.sql.Connection
import java.sql.SQLException
import java.sql.Types
import java.time.Duration

private const val ORACLE_GOT_IT = 0
private const val ORACLE_TIMED_OUT = 1
private const val ORACLE_ALREADY_OURS = 4
private const val ORACLE_PLSQL_ERROR = 6550
private const val ORACLE_X_MODE = 6
private const val PARAM_NAME = 1
private const val PARAM_STATUS = 2
private const val PARAM_TIMEOUT = 3
private val NOTHING_TO_RELEASE: () -> Unit = {}

/**
 * `DBMS_LOCK.REQUEST` on a handle from `DBMS_LOCK.ALLOCATE_UNIQUE(name)`: the lock is identified by its name, so two
 * schemas, or an application's own locks, cannot collide the way a number derived from a hash could.
 * `release_on_commit` is off (Oracle commits at every DDL statement). A user who may not execute `DBMS_LOCK`
 * (ORA-06550) creates without a lock, and [warn] says so once (decision 6): concurrent first starts are then
 * unprotected.
 */
internal fun JdbcTransaction.lockOracle(name: String, timeout: Duration, warn: (String) -> Unit): () -> Unit {
    val jdbc = connection.connection as Connection
    val status = oracleStatus(jdbc, name, timeout)
    if (status == null) {
        warn(unlockedMessage(jdbc, name))
        return NOTHING_TO_RELEASE
    }
    return when (status) {
        ORACLE_GOT_IT, ORACLE_ALREADY_OURS -> ({ releaseOracle(jdbc, name) })
        ORACLE_TIMED_OUT -> throw lockTimedOut(timeout)
        else -> throw StoreFailure("DBMS_LOCK.REQUEST for the schema creation lock answered $status")
    }
}

/** The WARN of the Oracle fallback: which store (lock name), which database and user, why, and the consequence. */
internal fun unlockedMessage(jdbc: Connection, name: String): String =
    "Travako store '$name': the Oracle user '${jdbc.metaData.userName}' on '${maskedUrl(jdbc.metaData.url)}' " +
            "may not execute SYS.DBMS_LOCK, so the creation of the schema (schema-mode create) is not serialized and " +
        "nodes that start for the first time at the same moment are unprotected; grant EXECUTE ON SYS.DBMS_LOCK to " +
            "that user, or create the schema once (Liquibase, or one node)"

/** The answer of `DBMS_LOCK.REQUEST`, or null when this user may not execute the package. */
private fun oracleStatus(jdbc: Connection, name: String, timeout: Duration): Int? =
    oracleAnswer { requestOracle(jdbc, name, wholeSeconds(timeout)) }

/**
 * Runs [request]; null means "no grant": ORA-06550 that is PLS-00201 naming `DBMS_LOCK`. Any other failure, including
 * other PL/SQL compile errors (a mistake in our own block), is a [StoreFailure] with the cause kept, so it is never
 * mistaken for a missing grant.
 */
internal fun oracleAnswer(request: () -> Int): Int? = try {
    request()
} catch (e: SQLException) {
    if (isMissingGrant(e)) null else throw StoreFailure("DBMS_LOCK.REQUEST for the schema creation lock failed", e)
}

/** True for ORA-06550 with PLS-00201 on `DBMS_LOCK`: the user may not execute the package. */
internal fun isMissingGrant(e: SQLException): Boolean {
    val text = e.message.orEmpty().uppercase()
    return e.errorCode == ORACLE_PLSQL_ERROR && "PLS-00201" in text && "DBMS_LOCK" in text
}

/**
 * The JDBC URL without credentials and parameters, for the log. Removed: the `user/password@` form of every Oracle
 * driver type (thin, oci8, ...; the prefix in any case), `user:password@` before a host, and everything from the first
 * `?` or `;` (where `user=` and `password=` travel).
 */
internal fun maskedUrl(url: String?): String = url.orEmpty()
    .replace(Regex("^(jdbc:oracle:[a-z0-9]+:)[^@/]*/.*@", RegexOption.IGNORE_CASE), "$1@")
    .replace(Regex("//[^/@?;]*@"), "//")
    .substringBefore('?')
    .substringBefore(';')

private fun requestOracle(jdbc: Connection, name: String, seconds: Long): Int =
    jdbc.prepareCall(
        "DECLARE h VARCHAR2(128); BEGIN DBMS_LOCK.ALLOCATE_UNIQUE(?, h); " +
                "? := DBMS_LOCK.REQUEST(lockhandle => h, lockmode => $ORACLE_X_MODE, timeout => ?, " +
                "release_on_commit => FALSE); END;",
    ).use { call ->
        call.setString(PARAM_NAME, name)
        call.registerOutParameter(PARAM_STATUS, Types.INTEGER)
        call.setLong(PARAM_TIMEOUT, seconds)
        call.execute()
        call.getInt(PARAM_STATUS)
    }

private fun releaseOracle(jdbc: Connection, name: String) {
    val sql = "DECLARE h VARCHAR2(128); BEGIN DBMS_LOCK.ALLOCATE_UNIQUE(?, h); ? := DBMS_LOCK.RELEASE(h); END;"
    jdbc.prepareCall(sql).use { call ->
        call.setString(PARAM_NAME, name)
        call.registerOutParameter(PARAM_STATUS, Types.INTEGER)
        call.execute()
    }
}
