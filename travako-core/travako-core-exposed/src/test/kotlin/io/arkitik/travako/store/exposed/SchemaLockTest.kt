package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertSame

/** The parts of the schema lock that need no database: releasing without masking, and the wide lock key. */
internal class SchemaLockTest {
    @Test
    fun `a failing release does not mask the failure of the block and is kept as suppressed`() {
        val first = IllegalStateException("the block failed")
        val second = IllegalArgumentException("the release failed")
        val thrown = assertFailsWith<IllegalStateException> { withRelease({ throw second }) { throw first } }
        assertSame(first, thrown)
        assertEquals(listOf(second), thrown.suppressed.toList())
    }

    @Test
    fun `the release runs once after a block that succeeds and a failing release is then the failure`() {
        var released = 0
        assertEquals("done", withRelease({ released++ }) { "done" })
        assertEquals(1, released)
        val failure = IllegalArgumentException("the release failed")
        assertSame(failure, assertFailsWith<IllegalArgumentException> { withRelease({ throw failure }) { "done" } })
    }

    @Test
    fun `the release runs once after a block that fails`() {
        var released = 0
        assertFailsWith<IllegalStateException> { withRelease({ released++ }) { error("the block failed") } }
        assertEquals(1, released)
    }

    @Test
    fun `the lock key is stable, differs per schema name and uses more than 32 bits`() {
        val job = "travako.schema.travako_job"
        assertEquals(wideLockKey(job), wideLockKey(job))
        assertNotEquals(wideLockKey(job), wideLockKey("travako.schema.app_travako_job"))
        val keys = (1..KEYS).map { wideLockKey("travako.schema.p${it}_travako_job") }
        assertEquals(KEYS, keys.toSet().size)
        assertEquals(true, keys.any { it > Int.MAX_VALUE || it < Int.MIN_VALUE })
    }

    private companion object {
        const val KEYS = 1000
    }
}
