package io.arkitik.travako.bench

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A database name that is not known must stop the run, or its numbers could be taken for another database. */
internal class OptionsTest {
    @Test
    fun `the database defaults to h2 and h2 and postgres are accepted`() {
        assertEquals("h2", Options.parse(arrayOf("idle")).db)
        assertEquals("h2", Options.parse(arrayOf("idle", "--db", "h2")).db)
        assertEquals("postgres", Options.parse(arrayOf("idle", "--db", "postgres")).db)
    }

    @Test
    fun `an unknown database name is refused and the message names it`() {
        listOf("postgresql", "mysql", "").forEach { name ->
            val failure = assertFailsWith<IllegalArgumentException>(name) {
                Options.parse(arrayOf("idle", "--db", name))
            }
            assertTrue("unknown --db '$name'" in failure.message.orEmpty(), failure.message)
        }
    }
}
