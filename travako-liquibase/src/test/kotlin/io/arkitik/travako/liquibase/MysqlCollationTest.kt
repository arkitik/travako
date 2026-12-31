package io.arkitik.travako.liquibase

import java.sql.Connection
import kotlin.test.Test
import kotlin.test.assertEquals

private val BINARY_COLUMNS = listOf(
    "app_travako_job.cluster_name",
    "app_travako_job.handler",
    "app_travako_job.job_key",
    "app_travako_job.owner",
    "app_travako_runner.cluster_name",
    "app_travako_runner.runner_id",
)
private val PREFIX = mapOf("travako.table-prefix" to "app_", "travako.new-install" to "true")

private const val CASELESS = "VARCHAR(190) COLLATE utf8mb4_0900_ai_ci"

private const val BINARY_QUERY = "SELECT table_name, column_name FROM information_schema.columns " +
    "WHERE table_schema = database() AND collation_name = 'utf8mb4_0900_bin' AND table_name LIKE 'app\\_%'"

/** On MySQL the names Travako compares are binary, whatever the collation of the database. */
internal class MysqlCollationTest : MigrationBase(MYSQL) {
    @Test
    fun `a new install compares names exactly`() {
        val db = database()
        db.update(PREFIX)
        assertEquals(BINARY_COLUMNS, binaryColumns(db.connection()))
    }

    @Test
    fun `an install of an earlier v4 build is changed and keeps its rows`() {
        val db = database()
        db.update(PREFIX)
        db.connection().let { before ->
            before.createStatement().use {
                it.execute("ALTER TABLE app_travako_runner MODIFY runner_id $CASELESS NOT NULL")
                it.execute(
                    "INSERT INTO app_travako_runner VALUES ('c', 'r1', 'host', 'UP', 0, 0, 'test')",
                )
                it.execute("DELETE FROM DATABASECHANGELOG WHERE ID LIKE 'v4.0.0-binary-%'")
            }
            before.commit()
        }
        db.update(PREFIX)
        val after = db.connection()
        assertEquals(BINARY_COLUMNS, binaryColumns(after))
        assertEquals(1, Probe.count(after, "app_travako_runner"))
    }

    private fun binaryColumns(connection: Connection): List<String> =
        connection.createStatement().use { statement ->
            statement.executeQuery(BINARY_QUERY).use { rows ->
                generateSequence { if (rows.next()) "${rows.getString(1)}.${rows.getString(2)}" else null }.toList()
            }
        }.sorted()
}
