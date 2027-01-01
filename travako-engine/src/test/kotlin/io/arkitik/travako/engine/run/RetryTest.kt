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
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Retry, final failure and misfire through the runner: data-model JobSpec.maxAttempts, backoff and misfire. */
internal class RetryTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val dispatcher = ListenerDispatcher(listOf(recorder))
    private val running = RunningJobs()
    private val registry = HandlerRegistry().also { it.register("h", Job { error("boom") }) }
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val runner = JobRunner(
        Completions(kit.store, dispatcher),
        JobResolver(registry, null, MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))),
        OutcomeFactory(kit.store, Duration.ofSeconds(30)),
        RunExecutor(running, dispatcher, "r1", TimeoutWatch(timer)),
    )
    private val retrying = JobSpec("job", "h", EVERY_MINUTE, maxAttempts = 3, backoff = Duration.ofSeconds(10))

    private fun reclaim(): Claim {
        val request = ClaimRequest(CLUSTER_NAME, "r1", setOf("h"), emptySet(), emptySet(), 10, Duration.ofSeconds(30))
        return kit.store.claimDue(request).claims.single()
    }

    @Test
    fun `each failed try waits backoff times the try number`() {
        runner.run(kit.claim(retrying))
        var row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(kit.clock.instant().plusSeconds(10), row.nextFireAt)
        kit.clock.advance(Duration.ofSeconds(10))
        runner.run(reclaim())
        row = kit.store.find("c", "job")!!
        assertEquals(2, row.attempt)
        assertEquals(kit.clock.instant().plusSeconds(20), row.nextFireAt)
    }

    @Test
    fun `a failed try with an extremely long backoff is counted and not due again at once`() {
        runner.run(kit.claim(retrying.copy(backoff = Duration.ofMillis(Long.MAX_VALUE))))
        val row = kit.store.find("c", "job")!!
        assertEquals(1, row.attempt)
        assertEquals(kit.clock.instant().plus(Duration.ofDays(36_500)), row.nextFireAt)
    }

    @Test
    fun `the attempt number the job sees counts up`() {
        val seen = mutableListOf<Int>()
        registry.register("h", Job { seen += it.attempt; error("boom") })
        runner.run(kit.claim(retrying))
        kit.clock.advance(Duration.ofSeconds(10))
        runner.run(reclaim())
        assertEquals(listOf(1, 2), seen)
    }

    @Test
    fun `a recurring job whose attempts are used moves to its next fire with the attempt reset`() {
        val claim = kit.claim(retrying.copy(maxAttempts = 1))
        runner.run(claim)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(0, row.attempt)
        assertEquals(claim.scheduledAt.plus(Duration.ofMinutes(1)), row.nextFireAt)
        assertEquals("java.lang.IllegalStateException: boom", row.lastError)
        assertTrue(recorder.events.contains("failed:job:boom:retry=false"))
    }

    @Test
    fun `a once job whose attempts are used becomes failed`() {
        runner.run(kit.claim(JobSpec("job", "h", Schedule.once(kit.clock.instant()))))
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.FAILED, row.status)
        assertNull(row.nextFireAt)
    }

    @Test
    fun `a success after a retry clears the attempt count`() {
        runner.run(kit.claim(retrying))
        registry.register("h", Job { })
        kit.clock.advance(Duration.ofSeconds(10))
        runner.run(reclaim())
        assertEquals(0, kit.store.find("c", "job")!!.attempt)
    }

    @Test
    fun `a late claim under fire now runs once and the next fire is computed from now`() {
        var runs = 0
        registry.register("h", Job { runs++ })
        val late = kit.clock.instant().minusSeconds(600)
        runner.run(kit.claim(JobSpec("job", "h", EVERY_MINUTE), late))
        assertEquals(1, runs)
        assertTrue(kit.store.find("c", "job")!!.nextFireAt!! > kit.clock.instant())
    }

    @Test
    fun `a late claim under skip does not run and moves to a future fire`() {
        var runs = 0
        registry.register("h", Job { runs++ })
        val late = kit.clock.instant().minusSeconds(600)
        runner.run(kit.claim(JobSpec("job", "h", EVERY_MINUTE, misfire = JobSpec.Misfire.Skip), late))
        assertEquals(0, runs)
        assertTrue(kit.store.find("c", "job")!!.nextFireAt!! > kit.clock.instant())
    }

    @Test
    fun `every try of one fire has the same fire time and idempotency key`() {
        val seen = mutableListOf<Pair<java.time.Instant, String>>()
        registry.register("h", Job { seen += it.scheduledAt to it.idempotencyKey; error("boom") })
        runner.run(kit.claim(retrying))
        kit.clock.advance(Duration.ofSeconds(10))
        runner.run(reclaim())
        kit.clock.advance(Duration.ofSeconds(20))
        runner.run(reclaim())
        assertEquals(3, seen.size)
        assertEquals(1, seen.map { it.first }.toSet().size)
        assertEquals(1, seen.map { it.second }.toSet().size)
    }

    @Test
    fun `a retry after a long backoff is neither a misfire nor skipped`() {
        var runs = 0
        registry.register("h", Job { runs++; if (runs == 1) error("boom") })
        val skipping = retrying.copy(misfire = JobSpec.Misfire.Skip, backoff = Duration.ofSeconds(120))
        runner.run(kit.claim(skipping))
        kit.clock.advance(Duration.ofSeconds(120))
        runner.run(reclaim())
        assertEquals(2, runs)
    }

    @Test
    fun `the next fire after a retry stays on the grid of the first fire`() {
        registry.register("h", Job { error("boom") })
        val first = kit.claim(retrying.copy(maxAttempts = 2))
        runner.run(first)
        kit.clock.advance(Duration.ofSeconds(10))
        runner.run(reclaim())
        assertEquals(first.scheduledAt.plus(Duration.ofMinutes(1)), kit.store.find("c", "job")!!.nextFireAt)
    }
}

private const val CLUSTER_NAME = "c"
