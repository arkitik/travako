package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobFilter
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Table prefix (spec User Story 1, scenario 4) on every database. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class PrefixScenarios(target: TestTarget) : ScenarioBase(target) {
    @Test
    fun `with a prefix only the prefixed tables exist and are used`() {
        val store = store(ExposedStoreConfig(tablePrefix = "app_", schemaMode = SchemaMode.CREATE))
        assertTrue(store.upsertJob(job("a")).created)
        assertEquals(1, store.claimDue(request()).claims.size)
        assertEquals(listOf("APP_TRAVAKO_JOB", "APP_TRAVAKO_RUNNER"), target.travakoTables().sorted())
        assertEquals("1", target.scalar("SELECT COUNT(*) FROM app_travako_job"))
    }

    @Test
    fun `two stores with different prefixes in one database do not see each other`() {
        val first = store(ExposedStoreConfig(tablePrefix = "one_", schemaMode = SchemaMode.CREATE))
        val second = store(ExposedStoreConfig(tablePrefix = "two_", schemaMode = SchemaMode.CREATE))
        first.upsertJob(job("a"))
        assertEquals(emptyList(), second.list("c", JobFilter()))
        assertEquals(1, first.list("c", JobFilter()).size)
    }

    @Test
    fun `the longest prefix creates its tables and indexes`() {
        val prefix = "a".repeat(MAX_PREFIX)
        assertTrue(
            store(ExposedStoreConfig(tablePrefix = prefix, schemaMode = SchemaMode.CREATE))
                .upsertJob(job("a")).created
        )
    }

    private companion object {
        const val MAX_PREFIX = 31
    }
}

internal class H2PrefixScenarios : PrefixScenarios(H2Target())
internal class PostgresPrefixScenarios : PrefixScenarios(POSTGRES)
internal class MysqlPrefixScenarios : PrefixScenarios(MYSQL)
internal class OraclePrefixScenarios : PrefixScenarios(ORACLE)
