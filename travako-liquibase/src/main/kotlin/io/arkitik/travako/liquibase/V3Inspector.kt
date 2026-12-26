package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.CustomPreconditionFailedException
import liquibase.exception.LiquibaseException
import liquibase.snapshot.SnapshotGeneratorFactory
import liquibase.structure.DatabaseObject
import liquibase.structure.core.Column
import liquibase.structure.core.Table
import java.sql.SQLException

/** What the preconditions ask about the tables of a database; every failure is a refusal that says what failed. */
internal class V3Inspector(private val database: Database) {
    fun tableExists(name: String): Boolean = exists(table(name))

    fun columnExists(table: String, name: String): Boolean = exists(Column().setRelation(table(table)).setName(name))

    /** The columns of [columns] that [table] lacks, as `table.column`; the whole table is named when it is absent. */
    fun columnsMissing(table: String, columns: List<String>): List<String> {
        if (!tableExists(table)) return listOf("the table $table")
        return columns.filterNot { columnExists(table, it) }.map { "$table.$it" }
    }

    fun hasRows(table: String): Boolean {
        val connection = (database.connection as JdbcConnection).underlyingConnection
        return try {
            connection.createStatement().use { st ->
                st.executeQuery("SELECT COUNT(*) FROM $table").use { it.next() && it.getLong(1) > 0 }
            }
        } catch (e: SQLException) {
            throw CustomPreconditionFailedException("the table $table could not be read: ${e.message}", e)
        }
    }

    /** The tables of the schema whose name ends with [suffix] (lower case), under any prefix; names as stored. */
    fun tablesEndingWith(suffix: String): List<String> {
        val meta = (database.connection as JdbcConnection).underlyingConnection.metaData
        return try {
            listOf(suffix.lowercase(), suffix.uppercase()).flatMap { pattern ->
                meta.getTables(database.defaultCatalogName, database.defaultSchemaName, "%$pattern", arrayOf("TABLE"))
                    .use { rs -> generateSequence { if (rs.next()) rs.getString("TABLE_NAME") else null }.toList() }
            }.filter { it.lowercase().endsWith(suffix.lowercase()) }.distinct().sorted()
        } catch (e: SQLException) {
            throw CustomPreconditionFailedException("the tables of the schema could not be listed: ${e.message}", e)
        }
    }

    private fun table(name: String): Table = Table().setName(name)

    private fun exists(example: DatabaseObject): Boolean = try {
        val table = (example as? Table) ?: (example as Column).relation
        table.setSchema(database.defaultCatalogName, database.defaultSchemaName)
        SnapshotGeneratorFactory.getInstance().has(example, database)
    } catch (e: LiquibaseException) {
        throw CustomPreconditionFailedException("the v3 tables could not be inspected: ${e.message}", e)
    }
}
