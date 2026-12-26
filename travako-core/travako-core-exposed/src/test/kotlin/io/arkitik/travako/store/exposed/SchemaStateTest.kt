package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals

internal class SchemaStateTest {
    @Test
    fun `only the states of a missing table or column mean missing`() {
        val missing = listOf(
            Triple("42P01", 0, "PostgreSQL table"), Triple("42703", 0, "PostgreSQL column"),
            Triple("42S02", 1146, "MySQL table"), Triple("42S22", 1054, "MySQL or H2 column"),
            Triple("42S04", 42104, "H2 table"),
            Triple("42000", 942, "Oracle table"), Triple("42000", 904, "Oracle column"),
        )
        missing.forEach { (state, code, name) -> assertEquals(true, isMissingObject(state, code), name) }
    }

    @Test
    fun `a missing grant or another failure is not a missing table`() {
        val other = listOf(
            Triple("42501", 0, "PostgreSQL permission denied"), Triple("42000", 1142, "MySQL SELECT denied"),
            Triple("42000", 1064, "MySQL syntax"), Triple("08001", 0, "no connection"), Triple("", 0, "no state"),
        )
        other.forEach { (state, code, name) -> assertEquals(false, isMissingObject(state, code), name) }
    }
}
