package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.exceptions.ExposedSQLException
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import java.sql.SQLException

private const val INTEGRITY_VIOLATION = "23"

/**
 * Runs each store call in its own short transaction, exactly once; a database failure becomes a [StoreFailure]. The
 * store never retries or replays a statement or a transaction, not even one the database rolled back: a replay of a
 * call whose commit did succeed (a lost reply) would see "lost" and misreport it, and the loops of the engine try
 * again on their next beat anyway. Exposed's own retry is off for the same reason (see `StoreParts`).
 */
internal class Transactions(private val database: Database) {
    fun <T> run(block: JdbcTransaction.() -> T): T = try {
        transaction(database) { block() }
    } catch (e: ExposedSQLException) {
        throw StoreFailure("the database call failed: ${e.message}", e)
    } catch (e: SQLException) {
        throw StoreFailure("the database call failed: ${e.message}", e)
    }

    /** Like [run], but returns null instead of failing when the statement broke a unique or other constraint. */
    fun <T : Any> orNullOnConflict(block: JdbcTransaction.() -> T): T? = try {
        transaction(database) { block() }
    } catch (e: ExposedSQLException) {
        if (e.sqlState.startsWith(INTEGRITY_VIOLATION)) null else throw StoreFailure(e.message.orEmpty(), e)
    } catch (e: SQLException) {
        throw StoreFailure("the database call failed: ${e.message}", e)
    }
}
