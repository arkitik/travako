package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class HandlerRegistryTest {
    private val registry = HandlerRegistry()
    private val job = Job { }

    @Test
    fun `register find and unregister`() {
        registry.register("a", job)
        assertSame(job, registry.find("a"))
        assertEquals(setOf("a"), registry.names())
        assertTrue(registry.unregister("a"))
        assertFalse(registry.unregister("a"))
        assertNull(registry.find("a"))
    }

    @Test
    fun `a blank name is rejected`() {
        assertFailsWith<IllegalArgumentException> { registry.register(" ", job) }
    }

    @Test
    fun `names is a snapshot`() {
        registry.register("a", job)
        val before = registry.names()
        registry.register("b", job)
        assertEquals(setOf("a"), before)
    }
}
