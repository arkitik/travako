package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class ExposedStoreConfigTest {
    @Test
    fun `the defaults change nothing`() {
        val config = ExposedStoreConfig()
        assertEquals("", config.tablePrefix)
        assertEquals(SchemaMode.NONE, config.schemaMode)
    }

    @Test
    fun `a plain prefix is accepted`() {
        assertEquals("app_1", ExposedStoreConfig(tablePrefix = "app_1").tablePrefix)
    }

    @Test
    fun `a prefix with unusual characters is rejected with a clear message`() {
        listOf("1app", "a-b", "a b", "a;drop", "x".repeat(32), "_a").forEach {
            val error = assertFailsWith<IllegalArgumentException> { ExposedStoreConfig(tablePrefix = it) }
            assertTrue(error.message!!.contains("table prefix"), error.message)
        }
    }
}
