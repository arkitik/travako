package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull

internal class DatabaseTimeTest {
    @Test
    fun `every supported database has a time query, SQL Server included`() {
        listOf("h2", "postgresql", "mysql", "mariadb", "oracle", "sqlserver").forEach {
            assertNotNull(timeSql(it), it)
        }
    }

    @Test
    fun `a store started on a database with no known time query fails at the start and names the database`() {
        val database = TestDatabase()
        val failure = assertFailsWith<StoreFailure> {
            StoreParts(database.dataSource, ExposedStoreConfig(schemaMode = SchemaMode.CREATE), timeQueries = { null })
        }
        assertContains(failure.message.orEmpty().lowercase(), "h2")
    }

    @Test
    fun `a database that is not known has none and the failure is a store failure that names it`() {
        assertNull(timeSql("db2"))
        val failure = assertFailsWith<StoreFailure> { throw unsupportedClock("db2") }
        assertContains(failure.message.orEmpty(), "db2")
    }
}
