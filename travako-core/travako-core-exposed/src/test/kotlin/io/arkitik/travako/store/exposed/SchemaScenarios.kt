package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The schema modes (SC-005) on every database. */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class SchemaScenarios(target: TestTarget) : ScenarioBase(target) {
    private fun validate(source: javax.sql.DataSource = target.dataSource) =
        store(ExposedStoreConfig(schemaMode = SchemaMode.VALIDATE), source)

    @Test
    fun `none changes nothing`() {
        store(ExposedStoreConfig(schemaMode = SchemaMode.NONE))
        assertEquals(emptyList(), target.travakoTables())
    }

    @Test
    fun `create makes the tables and a job runs on them`() {
        val store = store()
        assertEquals(2, target.travakoTables().size)
        assertTrue(store.upsertJob(job("a")).created)
    }

    @Test
    fun `validate on an empty database names both tables`() {
        val error = assertFailsWith<StoreFailure> { validate() }
        val message = error.message.orEmpty()
        assertTrue("travako_job" in message && "travako_runner" in message, message)
    }

    @Test
    fun `validate accepts a complete schema`() {
        store()
        validate()
    }

    @Test
    fun `validate names a missing column`() {
        store()
        target.sql("ALTER TABLE travako_job DROP COLUMN handler")
        val error = assertFailsWith<StoreFailure> { validate() }
        assertTrue("travako_job.handler" in error.message.orEmpty(), error.message)
    }

    @Test
    fun `validate on an unreachable database says so and does not call the tables missing`() {
        store()
        val down = HookedDataSource(target.dataSource).apply { failConnections(skip = 0, times = MANY) }
        val error = assertFailsWith<StoreFailure> { validate(down) }
        assertTrue("could not be checked" in error.message.orEmpty(), error.message)
        assertTrue("missing" !in error.message.orEmpty(), error.message)
    }

    @Test
    fun `validate by a user without a grant says the schema could not be checked and does not call it missing`() {
        store()
        val limited = target.withoutGrants()
        org.junit.jupiter.api.Assumptions.assumeTrue(limited != null, "${target.name} cannot tell a grant from a table")
        val error = assertFailsWith<StoreFailure> { validate(limited!!) }
        assertTrue("could not be checked" in error.message.orEmpty(), error.message)
        assertTrue("incomplete" !in error.message.orEmpty(), error.message)
    }

    private companion object {
        const val MANY = 100
    }
}

internal class H2SchemaScenarios : SchemaScenarios(H2Target())
internal class PostgresSchemaScenarios : SchemaScenarios(POSTGRES)
internal class MysqlSchemaScenarios : SchemaScenarios(MYSQL)
internal class OracleSchemaScenarios : SchemaScenarios(ORACLE)
