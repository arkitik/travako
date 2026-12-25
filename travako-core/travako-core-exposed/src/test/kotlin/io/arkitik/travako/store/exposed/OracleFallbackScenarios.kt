package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.jdbc.Database
import org.junit.jupiter.api.BeforeEach
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Owner decision 6: on Oracle, a user who may not execute `DBMS_LOCK` creates the schema without a lock and the store
 * says so with a WARN. This test does not claim that concurrent creation is safe there; it checks only that creation
 * works, that the WARN names the store, the database and the reason and says the first start is unprotected, and that
 * the test user, who has the grant, gets no WARN.
 */
internal class OracleFallbackScenarios {
    // Lazy: the container is started by the first use, after the gate in reset() has had its say.
    private val limited by lazy { ORACLE.dataSourceFor(OracleUsers.NO_LOCK, OracleUsers.NO_LOCK) }
    private val warnings = mutableListOf<String>()

    @BeforeEach
    fun clean() {
        ORACLE.reset()
        dropLimitedTables()
    }

    private fun dropLimitedTables() {
        limited.connection.use { c ->
            listOf("TRAVAKO_JOB", "TRAVAKO_RUNNER").forEach { table ->
                runCatching { c.createStatement().use { it.execute("DROP TABLE $table") } }
            }
        }
    }

    private fun create(source: javax.sql.DataSource) = SchemaCheck(
        Transactions(Database.connect(source)), Tables(""), warn = { warnings += it },
    ).apply(SchemaMode.CREATE)

    private fun tablesOf(source: javax.sql.DataSource): Int = source.connection.use { c ->
        c.createStatement().use { st ->
            st.executeQuery("SELECT COUNT(*) FROM user_tables WHERE table_name LIKE 'TRAVAKO_%'").use {
                it.next()
                it.getInt(1)
            }
        }
    }

    @Test
    fun `a user without DBMS_LOCK still creates the schema and one WARN says the first start is unprotected`() {
        try {
            create(limited)
            assertEquals(2, tablesOf(limited))
            assertEquals(1, warnings.size, warnings.toString())
            val warning = warnings.single()
            listOf("'travako.schema.travako_job'", "'nolock'", "SYS.DBMS_LOCK", "unprotected").forEach {
                // Oracle reports the user name in upper case; the product message is right, so compare without case.
                assertTrue(warning.contains(it, ignoreCase = true), "the WARN lacks $it: $warning")
            }
        } finally {
            dropLimitedTables()
        }
    }

    @Test
    fun `a user who may execute DBMS_LOCK gets no WARN`() {
        create(ORACLE.dataSource)
        assertEquals(2, tablesOf(ORACLE.dataSource))
        assertEquals(emptyList(), warnings)
    }
}
