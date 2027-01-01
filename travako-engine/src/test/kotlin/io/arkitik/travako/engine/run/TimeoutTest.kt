package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** data-model JobSpec.timeout: the engine interrupts the worker, sets isCancelled and counts a failure. */
internal class TimeoutTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val dispatcher = ListenerDispatcher(listOf(recorder))
    private val registry = HandlerRegistry()
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val running = RunningJobs()
    private val runner = JobRunner(
        Completions(kit.store, dispatcher),
        JobResolver(registry, null, MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))),
        OutcomeFactory(kit.store, Duration.ofSeconds(30)),
        RunExecutor(running, dispatcher, "r1", TimeoutWatch(timer)),
    )
    private val limited = JobSpec("job", "h", EVERY_MINUTE, timeout = Duration.ofMillis(100), maxAttempts = 2)

    @AfterTest
    fun stop() {
        timer.shutdownNow()
    }

    @Test
    fun `a job with an extremely long timeout runs`() {
        registry.register("h", Job { })
        runner.run(kit.claim(limited.copy(timeout = Duration.ofMillis(Long.MAX_VALUE))))
        assertEquals(0, kit.store.find("c", "job")!!.attempt)
        assertTrue(recorder.events.any { it.startsWith("succeeded") }, "${recorder.events}")
    }

    @Test
    fun `a run that outlasts its timeout is interrupted cancelled and retried as a failure`() {
        val seen = CopyOnWriteArrayList<String>()
        registry.register("h", Job { ctx ->
            try {
                Thread.sleep(10_000)
            } catch (e: InterruptedException) {
                seen += "interrupted"
                if (ctx.isCancelled) seen += "cancelled"
                throw e
            }
        })
        runner.run(kit.claim(limited))
        assertEquals(listOf("interrupted", "cancelled"), seen)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(1, row.attempt)
        assertTrue(row.lastError!!.contains("timed out"))
        assertTrue(recorder.events.any { it.startsWith("failed:job:") && it.endsWith("retry=true") })
        assertEquals(0, running.count())
    }

    @Test
    fun `a job that ignores the interrupt and returns late still counts as a failure`() {
        registry.register("h", Job { Thread.sleep(300) })
        runner.run(kit.claim(limited.copy(maxAttempts = 1)))
        assertTrue(recorder.events.any { it.startsWith("failed:job:") })
        assertFalse(recorder.events.contains("succeeded:job"))
    }

    @Test
    fun `a run within its timeout succeeds and leaves no stray interrupt`() {
        registry.register("h", Job { })
        runner.run(kit.claim(limited.copy(timeout = Duration.ofMillis(200))))
        Thread.sleep(400)
        assertFalse(Thread.currentThread().isInterrupted)
        assertTrue(recorder.events.contains("succeeded:job"))
    }

    @Test
    fun `without a timeout a run is never cancelled`() {
        var cancelled = true
        registry.register("h", Job { Thread.sleep(150); cancelled = it.isCancelled })
        runner.run(kit.claim(limited.copy(timeout = null)))
        assertFalse(cancelled)
    }
}
