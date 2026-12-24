package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import org.jetbrains.exposed.v1.core.Column
import org.jetbrains.exposed.v1.core.Table
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.select
import java.sql.SQLException

/** Applies the [SchemaMode] at startup: nothing, a check that names what is missing, or creation (tests only). */
internal class SchemaCheck(private val tx: Transactions, private val tables: Tables) {
    fun apply(mode: SchemaMode) {
        when (mode) {
            SchemaMode.NONE -> Unit
            SchemaMode.CREATE -> tx.run { SchemaUtils.create(tables.jobs, tables.runners) }
            SchemaMode.VALIDATE -> validate()
        }
    }

    private fun validate() {
        val missing = listOf(tables.jobs, tables.runners).flatMap { missingOf(it) }
        if (missing.isNotEmpty()) {
            throw StoreFailure("the Travako schema is incomplete: missing ${missing.joinToString(", ")}")
        }
    }

    /** The table itself when it is absent, otherwise each absent column as `table.column`. */
    private fun missingOf(table: Table): List<String> {
        if (!exists { table.select(table.columns.first()).limit(1).toList() }) return listOf(table.tableName)
        return table.columns.filterNot { has(table, it) }.map { "${table.tableName}.${it.name}" }
    }

    private fun has(table: Table, column: Column<*>): Boolean = exists { table.select(column).limit(1).toList() }

    /**
     * False when the database says the table or column does not exist (see [isMissingObject]); any other failure,
     * such as an unreachable database or a missing grant, is a [StoreFailure] that says the schema could not be
     * checked.
     */
    private fun exists(probe: JdbcTransaction.() -> Unit): Boolean = try {
        tx.run(probe)
        true
    } catch (e: StoreFailure) {
        if (isMissing(e)) false else throw StoreFailure("the Travako schema could not be checked: ${e.message}", e)
    }

    private fun isMissing(failure: Throwable): Boolean = generateSequence(failure) { it.cause }
        .filterIsInstance<SQLException>().any { isMissingObject(it.sqlState.orEmpty(), it.errorCode) }
}

private val MISSING_STATES = setOf("42P01", "42703", "42S02", "42S04", "42S22")
private const val ORACLE_STATE = "42000"
private val ORACLE_MISSING_CODES = setOf(942, 904)

/**
 * Whether a failed probe means that the table or column does not exist: PostgreSQL `42P01`, `42703`; MySQL
 * `42S02`, `42S22`; H2 `42S04`, `42S22`; Oracle `42000` with ORA-00942 or ORA-00904.
 * Other 42xxx states, such as a missing grant (PostgreSQL `42501`, MySQL error 1142), are not "missing".
 * Oracle reports a table that the user may not see as
 * ORA-00942 too; that cannot be told apart.
 */
internal fun isMissingObject(sqlState: String, errorCode: Int): Boolean =
    sqlState in MISSING_STATES || (sqlState == ORACLE_STATE && errorCode in ORACLE_MISSING_CODES)
