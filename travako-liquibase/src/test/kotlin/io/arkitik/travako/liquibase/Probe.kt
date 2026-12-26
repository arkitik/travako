package io.arkitik.travako.liquibase

import java.sql.Connection

/** Reads the migrated database the way the tests need it. */
internal object Probe {
    /** A table that does not exist makes the count fail; the failed statement is rolled back. */
    fun exists(c: Connection, table: String): Boolean =
        runCatching { count(c, table) }.onFailure { c.rollback() }.isSuccess

    /** Runs a read and ends its transaction, so that no lock is held on the tables for the next statement. */
    private fun <T> read(c: Connection, block: () -> T): T = try {
        block()
    } finally {
        c.rollback()
    }

    fun count(c: Connection, table: String): Long = read(c) {
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM $table").use {
                it.next()
                it.getLong(1)
            }
        }
    }

    /** All rows of `travako_job` as column name (lower case) to text, ordered by cluster and key. */
    fun jobs(c: Connection, prefix: String = ""): List<Map<String, String?>> = read(c) {
        c.createStatement().use { st ->
            st.executeQuery("SELECT * FROM ${prefix}travako_job ORDER BY cluster_name, job_key").use { rs ->
                val names = (1..rs.metaData.columnCount).map { rs.metaData.getColumnLabel(it).lowercase() }
                val row = { names.mapIndexed { i, n -> n to rs.getString(i + 1) }.toMap() }
                generateSequence { if (rs.next()) row() else null }.toList()
            }
        }
    }

    fun job(c: Connection, cluster: String, key: String, prefix: String = ""): Map<String, String?> =
        jobs(c, prefix).single { it["cluster_name"] == cluster && it["job_key"] == key }

    /** The lower-case names of the indexes of [table], whatever case the database stores. */
    fun indexes(c: Connection, table: String): Set<String> = read(c) {
        if (c.metaData.databaseProductName.contains("Oracle")) oracleIndexes(c, table) else metaIndexes(c, table)
    }

    // Oracle's getIndexInfo needs the schema and, for exact results, runs ANALYZE; its catalog view is simpler.
    private fun oracleIndexes(c: Connection, table: String): Set<String> =
        c.prepareStatement("SELECT index_name FROM user_indexes WHERE table_name = ?").use { ps ->
            ps.setString(1, table.uppercase())
            ps.executeQuery().use { rs ->
                generateSequence { if (rs.next()) rs.getString(1).lowercase() else null }.toSet()
            }
        }

    private fun metaIndexes(c: Connection, table: String): Set<String> =
        listOf(table, table.uppercase(), table.lowercase()).flatMap { name ->
            c.metaData.getIndexInfo(null, null, name, false, false).use { rs ->
                generateSequence { if (rs.next()) rs.getString("INDEX_NAME")?.lowercase() else null }.toList()
            }
        }.toSet()

    /** The number of foreign keys of [table] (any case of its name) that point to another table. */
    fun foreignKeys(c: Connection, table: String): Int = read(c) {
        listOf(table, table.uppercase(), table.lowercase()).distinct().sumOf { name ->
            c.metaData.getImportedKeys(null, null, name).use { rs ->
                generateSequence { if (rs.next()) 1 else null }.count()
            }
        }
    }

    fun execute(c: Connection, sql: String) {
        c.createStatement().use { it.execute(sql) }
        c.commit()
    }
}
