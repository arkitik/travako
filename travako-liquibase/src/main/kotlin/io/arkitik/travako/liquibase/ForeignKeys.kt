package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.database.jvm.JdbcConnection
import liquibase.structure.core.Table
import java.sql.Connection
import java.sql.ResultSet

private const val ORACLE_REFERENCING = "SELECT c.owner, c.table_name FROM all_constraints c " +
        "JOIN all_constraints p ON c.r_owner = p.owner AND c.r_constraint_name = p.constraint_name " +
        "WHERE c.constraint_type = 'R' AND p.constraint_type IN ('P', 'U') AND p.owner = ? AND p.table_name = ?"
private const val ORACLE_GRANTS =
    "SELECT grantee FROM user_tab_privs_made WHERE table_name = ? AND privilege = 'REFERENCES'"

/** A table that points to a v3 table: [from] names it (with its schema where it is not ours), [to] is the v3 table. */
internal data class Referrer(val from: String, val to: String)

/**
 * The foreign keys that point at tables. JDBC metadata sees those of the connection's schema on every database; on
 * Oracle it does not see other schemas, so the catalog view of the constraints is read too, and, because a schema
 * the user cannot see can still have one, every schema that was granted REFERENCES on a table is reported as well.
 */
internal class ForeignKeys(private val database: Database) {
    private val connection: Connection get() = (database.connection as JdbcConnection).underlyingConnection

    /** Every distinct referrer of [tables]; a table that does not exist has none. */
    fun pointingAt(tables: List<String>): List<Referrer> = tables.flatMap { table ->
        val name = database.correctObjectName(table, Table::class.java)
        exported(name) + if (database.shortName == "oracle") oracle(name) else emptyList()
    }.distinct()

    private fun exported(table: String): List<Referrer> =
        connection.metaData.getExportedKeys(database.defaultCatalogName, database.defaultSchemaName, table).use { rs ->
            rows(rs) { Referrer(it.getString("FKTABLE_NAME"), table) }
        }

    private fun oracle(table: String): List<Referrer> {
        val owner = database.defaultSchemaName
        val viaConstraints = connection.prepareStatement(ORACLE_REFERENCING).use { ps ->
            ps.setString(1, owner)
            ps.setString(2, table)
            ps.executeQuery().use { rs -> rows(rs) { Referrer("${it.getString(1)}.${it.getString(2)}", table) } }
        }
        val viaGrants = connection.prepareStatement(ORACLE_GRANTS).use { ps ->
            ps.setString(1, table)
            ps.executeQuery().use { rs ->
                rows(rs) { Referrer("schema ${it.getString(1)} (granted REFERENCES, may have a foreign key)", table) }
            }
        }
        return viaConstraints + viaGrants
    }

    private fun <T> rows(rs: ResultSet, read: (ResultSet) -> T): List<T> =
        generateSequence { if (rs.next()) read(rs) else null }.toList()
}
