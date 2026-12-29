package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.REQUEST
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.captureLogs
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobFactory
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.Outcome
import java.time.Clock
import java.time.Duration
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** A claim store whose `complete` can be switched off, like a database that is briefly unreachable. */
private class FlakyClaims(private val inner: ClaimStore) : ClaimStore by inner {
    @Volatile
    var down = false

    override fun complete(claim: Claim, outcome: Outcome): Boolean {
        if (down) error("store down")
        return inner.complete(claim, outcome)
    }
}

/** A run must always end in a stored outcome: never a job left RUNNING because the engine dropped an exception. */
internal class JobRunnerRecoveryTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val dispatcher = ListenerDispatcher(listOf(recorder))
    private val registry = HandlerRegistry()
    private val claims = FlakyClaims(kit.store)
    private val completions = Completions(claims, dispatcher)
    private val running = RunningJobs()
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val outcomes = OutcomeFactory(NextFireCalculator(), kit.store, Duration.ofSeconds(30))
    private val executor = RunExecutor(running, dispatcher, "r1", TimeoutWatch(timer))
    private val missing = MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))

    private fun runner(factory: JobFactory? = null) =
        JobRunner(completions, JobResolver(registry, factory, missing), outcomes, executor)

    @AfterTest
    fun stop() {
        timer.shutdownNow()
    }

    @Test
    fun `a store failure while completing is retried by flush until the outcome is stored`() {
        registry.register("h", Job { })
        claims.down = true
        runner().run(kit.claim())
        assertEquals(JobStatus.RUNNING, kit.store.find("c", "job")?.status)
        assertEquals(1, completions.pending())
        completions.flush(storeReachable = false)
        assertEquals(1, completions.pending())
        claims.down = false
        completions.flush(storeReachable = false)
        assertEquals(0, completions.pending())
        assertEquals(JobStatus.WAITING, kit.store.find("c", "job")?.status)
        assertFalse(recorder.events.any { it.startsWith("leaseLost") })
    }

    @Test
    fun `a pending completion whose lease was lost meanwhile is dropped`() {
        registry.register("h", Job { })
        val claim = kit.claim()
        claims.down = true
        runner().run(claim)
        kit.store.deleteJob("c", "job")
        claims.down = false
        completions.flush(storeReachable = false)
        assertEquals(0, completions.pending())
    }

    @Test
    fun `a job factory that throws fails the run instead of leaving the job running`() {
        val throwing = JobFactory { error("factory bug") }
        runner(throwing).run(kit.claim(JobSpec("job", "class:x.Y", EVERY_MINUTE, maxAttempts = 2)))
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(1, row.attempt)
        assertTrue(row.lastError!!.contains("factory bug"))
        assertTrue(recorder.events.contains("storeError:run"))
    }

    @Test
    fun `a run cut short by shutdown is handed back and not reported as a failure`() {
        val started = CountDownLatch(1)
        registry.register("h", Job {
            started.countDown()
            Thread.sleep(10_000)
        })
        val worker = Thread { runner().run(kit.claim()) }.also { it.start() }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        running.cancelAll()
        worker.join(10_000)
        val row = kit.store.find("c", "job")
        assertEquals(JobStatus.WAITING to 0, row?.status to row?.attempt)
        assertEquals(listOf("claimed:job", "started:job"), recorder.events.toList())
    }

    private fun row() = checkNotNull(kit.store.find("c", "job"))

    private fun once(misfire: JobSpec.Misfire = JobSpec.Misfire.FireNow) =
        JobSpec("job", "h", Schedule.once(kit.clock.instant()), misfire = misfire)

    /** Runs a claim on its own thread, shuts the runs down once the job has started, and waits for the end. */
    private fun shutDownWhileRunning(spec: JobSpec, job: (JobContext) -> Unit) {
        val started = CountDownLatch(1)
        registry.register("h", Job {
            started.countDown()
            job(it)
        })
        val claim = kit.claim(spec)
        val worker = Thread { runner().run(claim) }.also { it.start() }
        assertTrue(started.await(10, TimeUnit.SECONDS))
        running.cancelAll()
        worker.join(10_000)
    }

    private fun assertHandedBack() {
        assertEquals(JobStatus.WAITING, row().status)
        assertEquals(row().lastFireAt, row().nextFireAt)
        assertEquals(0, row().attempt)
        assertEquals(listOf("claimed:job", "started:job"), recorder.events.toList())
    }

    @Test
    fun `a once job that returns after seeing the shutdown cancel is handed back, not done`() {
        shutDownWhileRunning(once()) { while (!it.isCancelled) Thread.onSpinWait() }
        assertHandedBack()
    }

    @Test
    fun `a job that swallows the shutdown interrupt and returns is handed back`() {
        shutDownWhileRunning(once()) {
            try {
                Thread.sleep(10_000)
            } catch (_: InterruptedException) {
                // swallowed on purpose: this is the job under test
            }
        }
        assertHandedBack()
    }

    @Test
    fun `an interrupted skip job runs when it is claimed again long after its fire time`() {
        shutDownWhileRunning(once(JobSpec.Misfire.Skip)) { while (!it.isCancelled) Thread.onSpinWait() }
        var ran = false
        kit.clock.advance(Duration.ofMinutes(5))
        val claim = kit.store.claimDue(REQUEST).claims.single()
        registry.register("h", Job { ran = true })
        runner().run(claim)
        assertTrue(ran)
        assertEquals(JobStatus.DONE, row().status)
    }

    @Test
    fun `a skip job reclaimed from a dead node runs when it is claimed again`() {
        var ran = false
        registry.register("h", Job { ran = true })
        kit.claim(once(JobSpec.Misfire.Skip))
        kit.clock.advance(Duration.ofMinutes(5))
        kit.store.reclaimExpired("c")
        runner().run(kit.store.claimDue(REQUEST).claims.single())
        assertTrue(ran)
        assertFalse(recorder.events.contains("skipped:job"))
    }

    @Test
    fun `a lost run that is handed back tells the listeners once and says nothing was lost from the row`() {
        registry.register("h", Job {
            running.current().single().loseLease()
            assertTrue(it.isCancelled)
        })
        val logs = captureLogs { runner().run(kit.claim(once())) }
        assertEquals(JobStatus.WAITING, row().status)
        assertEquals(listOf("claimed:job", "started:job", "leaseLost:job"), recorder.events.toList())
        assertFalse(logs.any { "result not recorded" in it.formattedMessage })
    }

    @Test
    fun `a lost run that throws without seeing the cancel is a counted failure`() {
        registry.register("h", Job {
            running.current().single().loseLease()
            error("boom")
        })
        runner().run(kit.claim(JobSpec("job", "h", EVERY_MINUTE, maxAttempts = 2)))
        assertEquals(1, row().attempt)
        assertTrue(row().lastError!!.contains("boom"))
    }
}
