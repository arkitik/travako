package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.JobAdmin
import io.arkitik.travako.engine.SpecWriter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.REQUEST
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import io.arkitik.travako.store.Claim
import org.slf4j.MDC
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class JobRunnerTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val dispatcher = ListenerDispatcher(listOf(recorder))
    private val running = RunningJobs()
    private val registry = HandlerRegistry()
    private val missing = MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))
    private val outcomes = OutcomeFactory(kit.store, Duration.ofSeconds(30))
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val executor = RunExecutor(running, dispatcher, "r1", TimeoutWatch(timer))
    private val completions = Completions(kit.store, dispatcher)
    private val runner = JobRunner(completions, JobResolver(registry, null, missing), outcomes, executor)

    private fun run(claim: Claim) = runner.run(claim)

    @Test
    fun `the job receives its params scheduled time attempt fence and idempotency key`() {
        var seen: JobContext? = null
        registry.register("h", Job { seen = it })
        val claim = kit.claim(JobSpec("k", "h", EVERY_MINUTE, mapOf("p" to "v")))
        run(claim)
        val ctx = seen!!
        assertEquals(mapOf("p" to "v"), ctx.params)
        assertEquals(claim.scheduledAt, ctx.scheduledAt)
        assertEquals(1, ctx.attempt)
        assertEquals(claim.fence, ctx.fence)
        assertEquals("c/k/${claim.scheduledAt}", ctx.idempotencyKey)
    }

    @Test
    fun `the thread and the log context name the job while it runs`() {
        var thread = ""
        var context = emptyMap<String, String>()
        registry.register("h", Job {
            thread = Thread.currentThread().name
            context = MDC.getCopyOfContextMap().orEmpty()
        })
        val before = Thread.currentThread().name
        val claim = kit.claim()
        run(claim)
        assertEquals("$before [job]", thread)
        assertEquals(
            mapOf("travako.job" to "job", "travako.runner" to "r1", "travako.fence" to claim.fence.toString()), context,
        )
        assertEquals(before, Thread.currentThread().name)
        assertTrue(MDC.getCopyOfContextMap().orEmpty().isEmpty())
    }

    @Test
    fun `success completes the claim with the next fire and tells the listener`() {
        registry.register("h", Job { })
        val claim = kit.claim()
        run(claim)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(claim.scheduledAt.plus(Duration.ofMinutes(1)), row.nextFireAt)
        assertEquals(listOf("claimed:job", "started:job", "succeeded:job"), recorder.events)
    }

    @Test
    fun `a throwing job is retried until its attempts are used`() {
        registry.register("h", Job { error("boom") })
        run(kit.claim(JobSpec("job", "h", EVERY_MINUTE, maxAttempts = 2)))
        val row = kit.store.find("c", "job")!!
        assertEquals(1, row.attempt)
        assertEquals("java.lang.IllegalStateException: boom", row.lastError)
        assertTrue(recorder.events.contains("failed:job:boom:retry=true"))
    }

    @Test
    fun `a missing handler releases the claim and reports it`() {
        val claim = kit.claim()
        run(claim)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(claim.scheduledAt, row.nextFireAt)
        assertEquals(setOf("h"), missing.excluded())
        assertEquals(listOf("missing:job:h"), recorder.events)
    }

    @Test
    fun `a misfire under the skip policy is skipped without running the job`() {
        var ran = false
        registry.register("h", Job { ran = true })
        val late = kit.clock.instant().minusSeconds(120)
        run(kit.claim(JobSpec("job", "h", EVERY_MINUTE, misfire = JobSpec.Misfire.Skip), late))
        assertEquals(false, ran)
        assertEquals(listOf("skipped:job"), recorder.events)
    }

    @Test
    fun `a late fire that runs anyway is reported as a misfire`() {
        registry.register("h", Job { })
        run(kit.claim(at = kit.clock.instant().minusSeconds(120)))
        assertEquals(listOf("claimed:job", "started:job", "misfire:job", "succeeded:job"), recorder.events)
    }

    @Test
    fun `running a fire again after it was cut short is not a misfire, however late`() {
        registry.register("h", Job { })
        kit.claim()
        kit.clock.advance(Duration.ofMinutes(5))
        kit.store.reclaimExpired("c")
        run(kit.store.claimDue(REQUEST).claims.single())
        assertEquals(listOf("claimed:job", "started:job", "succeeded:job"), recorder.events)
    }

    @Test
    fun `a job removed during its run drops the result and reports a lost lease`() {
        registry.register("h", Job { kit.store.deleteJob("c", "job") })
        run(kit.claim())
        assertTrue(recorder.events.contains("leaseLost:job"))
    }

    @Test
    fun `a once job rescheduled during its run fires again at the new time`() {
        val at = kit.clock.instant().plus(Duration.ofDays(1))
        val admin = JobAdmin("c", kit.store, SpecWriter("c", kit.store, kit.store))
        registry.register("h", Job { admin.reschedule("job", Schedule.once(at)) })
        run(kit.claim(JobSpec("job", "h", Schedule.once(kit.clock.instant()))))
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(at, row.nextFireAt)
    }
}
