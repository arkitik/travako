package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import io.arkitik.travako.store.StoreClock
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A store clock that can be unreachable, for good or for a number of reads. */
private class FlakyClock(private val inner: StoreClock) : StoreClock {
    @Volatile
    var down = false

    @Volatile
    var failures = 0

    override fun now(): Instant {
        if (failures > 0) {
            failures--
            error("clock down")
        }
        if (down) error("clock down")
        return inner.now()
    }
}

/** A database outage around a run must not change what the run is stored as. */
internal class JobRunnerOutageTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val dispatcher = ListenerDispatcher(listOf(recorder))
    private val registry = HandlerRegistry()
    private val clock = FlakyClock(kit.store)
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val runner = JobRunner(
        Completions(kit.store, dispatcher),
        JobResolver(registry, null, MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))),
        OutcomeFactory(clock, Duration.ofSeconds(30)),
        RunExecutor(RunningJobs(), dispatcher, "r1", TimeoutWatch(timer)),
    )

    @AfterTest
    fun stop() {
        timer.shutdownNow()
    }

    private fun row() = checkNotNull(kit.store.find("c", "job"))

    private fun once(misfire: JobSpec.Misfire = JobSpec.Misfire.FireNow) =
        JobSpec("job", "h", Schedule.once(kit.clock.instant()), misfire = misfire)

    @Test
    fun `a successful run keeps its outcome when the clock goes down during it`() {
        registry.register("h", Job { clock.down = true })
        val claim = kit.claim(JobSpec("job", "h", EVERY_MINUTE))
        runner.run(claim)
        assertEquals(JobStatus.WAITING, row().status)
        assertEquals(claim.scheduledAt.plus(Duration.ofMinutes(1)), row().nextFireAt)
        assertTrue(recorder.events.any { it.startsWith("succeeded") })
    }

    @Test
    fun `a failed run keeps its attempt and error when the clock goes down during it`() {
        registry.register("h", Job {
            clock.down = true
            error("boom")
        })
        val spec = JobSpec("job", "h", EVERY_MINUTE, maxAttempts = 3, backoff = Duration.ofSeconds(10))
        runner.run(kit.claim(spec))
        assertEquals(1, row().attempt)
        assertTrue(row().lastError!!.contains("boom"))
        val wait = Duration.between(kit.clock.instant(), row().nextFireAt)
        assertTrue(wait >= Duration.ofSeconds(10) && wait < Duration.ofSeconds(20), "retry after $wait")
    }

    @Test
    fun `one failed clock read at completion does not fail a successful once job`() {
        registry.register("h", Job { clock.failures = 1 })
        runner.run(kit.claim(once()))
        assertEquals(JobStatus.DONE, row().status)
    }

    @Test
    fun `a claim whose first clock read fails is handed back without running`() {
        var ran = false
        registry.register("h", Job { ran = true })
        val claim = kit.claim(once(JobSpec.Misfire.Skip))
        clock.failures = 1
        runner.run(claim)
        assertFalse(ran)
        assertEquals(JobStatus.WAITING to 0, row().status to row().attempt)
        assertTrue(recorder.events.contains("storeError:run"))
    }
}
