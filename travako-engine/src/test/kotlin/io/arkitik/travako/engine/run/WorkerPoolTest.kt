package io.arkitik.travako.engine.run

import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class WorkerPoolTest {
    @Test
    fun `a running task holds a slot and frees it afterwards`() {
        val freed = AtomicInteger()
        val pool = WorkerPool(Executor { it.run() }, 3) { freed.incrementAndGet() }
        var duringRun = -1
        pool.submit { duringRun = pool.freeSlots() }
        assertEquals(2, duringRun)
        assertEquals(3, pool.freeSlots())
        assertEquals(1, freed.get())
    }

    @Test
    fun `a failing task still frees its slot`() {
        val pool = WorkerPool(Executor { it.run() }, 1)
        runCatching { pool.submit { error("boom") } }
        assertEquals(1, pool.freeSlots())
    }

    @Test
    fun `await idle waits for running tasks and reports a timeout`() {
        val executor = Executors.newSingleThreadExecutor()
        val release = CountDownLatch(1)
        val pool = WorkerPool(executor, 1)
        pool.submit { release.await() }
        assertEquals(0, pool.freeSlots())
        assertFalse(pool.awaitIdle(Duration.ofMillis(20)))
        release.countDown()
        assertTrue(pool.awaitIdle(Duration.ofSeconds(5)))
        executor.shutdownNow()
    }
}
