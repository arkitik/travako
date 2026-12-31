package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.slf4j.LoggerFactory
import java.time.Duration

private val NO_RELEASE: () -> Unit = {}
private val log = LoggerFactory.getLogger(SchemaLock::class.java)

/** The default way to report a fallback: a WARN in the log of the store. */
internal val LOG_WARN: (String) -> Unit = { log.warn(it) }

/** The longest a node waits for another node that is creating the schema. */
internal val DEFAULT_SCHEMA_LOCK_TIMEOUT: Duration = Duration.ofSeconds(30)

/**
 * Serializes schema creation between nodes (spec 002 follow-up, decision 5): [held] takes a database lock named
 * [name], runs the block on the same connection and releases the lock. Nothing is retried: a node that finds the lock
 * taken waits up to [timeout] and then fails with a [StoreFailure] that says so.
 *
 * PostgreSQL `pg_advisory_xact_lock` (released with the transaction), MySQL and MariaDB `GET_LOCK`, Oracle
 * `DBMS_LOCK.REQUEST` (when the user may execute it) and, for H2, a lock in this JVM. An unknown database, or an Oracle
 * user without `EXECUTE` on `DBMS_LOCK`, creates without a lock, as `SchemaMode.CREATE` did before; on Oracle that
 * fallback is reported once per store start with a WARN (owner decision 6) because concurrent first starts are then
 * unprotected.
 */
internal class SchemaLock(
    private val tx: Transactions,
    private val name: String,
    private val timeout: Duration = DEFAULT_SCHEMA_LOCK_TIMEOUT,
    private val warn: (String) -> Unit = LOG_WARN,
) {
    fun <T> held(block: JdbcTransaction.() -> T): T = tx.run {
        val release = acquire()
        withRelease(release) { block() }
    }

    private fun JdbcTransaction.acquire(): () -> Unit = when (currentDialect.name.lowercase()) {
        "postgresql" -> lockPostgres(name, timeout).let { NO_RELEASE }
        "mysql", "mariadb" -> lockMysql(name, timeout)
        "oracle" -> lockOracle(name, timeout, warn)
        "h2" -> lockH2(name, timeout)
        else -> NO_RELEASE
    }
}

/**
 * Runs [block], then [release]. When the block fails, a failing release is added to that failure as suppressed, so the
 * original failure is the one that is thrown; when only the release fails, its failure is thrown.
 */
// Exception is caught on purpose: whatever the block threw is rethrown unchanged after the release was tried.
@Suppress("TooGenericExceptionCaught")
internal fun <T> withRelease(release: () -> Unit, block: () -> T): T {
    val result = try {
        block()
    } catch (failure: Exception) {
        try {
            release()
        } catch (releaseFailure: Exception) {
            failure.addSuppressed(releaseFailure)
        }
        throw failure
    }
    release()
    return result
}

/** The lock name of a schema: one per table prefix, so that unrelated prefixes do not wait for each other. */
internal fun schemaLockName(tables: Tables): String = "travako.schema.${tables.jobs.tableName}"

/** The failure of a node that waited [timeout] for the schema lock. */
internal fun lockTimedOut(timeout: Duration, cause: Throwable? = null) = StoreFailure(
    "the schema creation lock was not obtained within ${timeout.toMillis()} ms: another node is creating the " +
            "schema; start again when it is done, or create the schema once (Liquibase, or one node with " +
            "schema-mode create)",
    cause,
)
