package io.arkitik.travako.liquibase

import java.sql.Connection

/**
 * The two shapes of the v3 job table that are read (spec 004 research R2). The released v2.4.5 and v3.0.3 keep the
 * cluster in the `travako_server` table, referenced by `server_uuid` ([SERVER_TABLE]); an unreleased shape has the
 * `server_key` column on the job table itself ([SERVER_KEY]). Neither is ever altered.
 */
internal enum class V3Layout {
    SERVER_KEY,
    SERVER_TABLE,
    ;

    companion object {
        /** The layout of [jobsTable] from its columns; null when it has neither `server_key` nor `server_uuid`. */
        fun detect(connection: Connection, jobsTable: String): V3Layout? =
            of(columnNames(connection, jobsTable)::contains)

        /** The layout of a table for which [has] tells whether a column (lower case) exists. */
        fun of(has: (String) -> Boolean): V3Layout? = when {
            has("server_key") -> SERVER_KEY
            has("server_uuid") -> SERVER_TABLE
            else -> null
        }

        private fun columnNames(connection: Connection, table: String): Set<String> =
            connection.createStatement().use { st ->
                st.executeQuery("SELECT * FROM $table WHERE 1 = 0").use { rs ->
                    val meta = rs.metaData
                    (1..meta.columnCount).map { meta.getColumnName(it).lowercase() }.toSet()
                }
            }
    }
}
