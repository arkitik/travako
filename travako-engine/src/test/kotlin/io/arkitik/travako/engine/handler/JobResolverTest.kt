package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job
import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

internal class JobResolverTest {
    private val clock = MutableClock()
    private val registry = HandlerRegistry()
    private val created = Job { }
    private val factory = JobFactory { name -> if (name == "com.acme.A") created else null }
    private val missing = MissingHandlerCache(clock, Duration.ofMinutes(1))
    private val resolver = JobResolver(registry, factory, missing)

    @Test
    fun `a named handler is resolved from the registry`() {
        val job = Job { }
        registry.register("daily", job)
        assertSame(job, resolver.resolve("daily"))
        assertNull(resolver.resolve("other"))
    }

    @Test
    fun `a class handler is resolved by the factory`() {
        assertSame(created, resolver.resolve("class:com.acme.A"))
        assertNull(resolver.resolve("class:com.acme.B"))
    }

    @Test
    fun `a registered class handler wins over the factory`() {
        val own = Job { }
        registry.register("class:com.acme.A", own)
        assertSame(own, resolver.resolve("class:com.acme.A"))
    }

    @Test
    fun `without a factory class handlers are not claimed lazily`() {
        val plain = JobResolver(registry, null, missing)
        assertTrue(plain.prefixes().isEmpty())
        assertNull(plain.resolve("class:com.acme.A"))
        assertEquals(setOf("class:"), resolver.prefixes())
    }

    @Test
    fun `a missing handler is excluded until the cache entry expires`() {
        resolver.markMissing("class:com.acme.B")
        assertEquals(setOf("class:com.acme.B"), resolver.excluded())
        clock.advance(Duration.ofMinutes(2))
        assertTrue(resolver.excluded().isEmpty())
    }

    @Test
    fun `registering a handler lifts its exclusion at once`() {
        resolver.markMissing("late")
        assertEquals(setOf("late"), resolver.excluded())
        registry.register("late", Job { })
        assertTrue(resolver.excluded().isEmpty())
        registry.unregister("late")
        assertTrue(resolver.excluded().isEmpty())
    }
}
