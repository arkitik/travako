package io.arkitik.travako.engine.handler

import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.concurrent.thread

internal class MissingHandlerCacheTest {
    private val clock = MutableClock()
    private val cache = MissingHandlerCache(clock, Duration.ofSeconds(60))

    @Test
    fun `a marked handler is excluded until its entry expires`() {
        cache.markMissing("class:x.Gone")
        assertEquals(setOf("class:x.Gone"), cache.excluded())
        clock.advance(Duration.ofSeconds(59))
        assertEquals(setOf("class:x.Gone"), cache.excluded())
        clock.advance(Duration.ofSeconds(1))
        assertTrue(cache.excluded().isEmpty())
    }

    @Test
    fun `marking again extends the entry`() {
        cache.markMissing("h")
        clock.advance(Duration.ofSeconds(40))
        cache.markMissing("h")
        clock.advance(Duration.ofSeconds(40))
        assertEquals(setOf("h"), cache.excluded())
    }

    @Test
    fun `nothing is excluded at first`() {
        assertTrue(cache.excluded().isEmpty())
    }

    @Test
    fun `excluded can be read while an entry is cleared`() {
        val churn = thread {
            while (!Thread.currentThread().isInterrupted) {
                cache.markMissing("h")
                cache.clear("h")
            }
        }
        try {
            repeat(SNAPSHOTS) { cache.excluded() }
        } finally {
            churn.interrupt()
            churn.join()
        }
    }

    private companion object {
        const val SNAPSHOTS = 1_000_000
    }
}
