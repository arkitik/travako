package io.arkitik.travako.engine.run

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.EVERY_MINUTE
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.handler.JobFactory
import io.arkitik.travako.engine.handler.JobResolver
import io.arkitik.travako.engine.handler.MissingHandlerCache
import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.TravakoListener
import java.time.Clock
import java.time.Duration
import java.util.concurrent.Executors
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** An Error outside the handler (a factory, a listener) must not leave the row RUNNING with a lease that never ends. */
internal class JobRunnerErrorTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val registry = HandlerRegistry()
    private val timer = Executors.newSingleThreadScheduledExecutor { Thread(it).apply { isDaemon = true } }
    private val outcomes = OutcomeFactory(NextFireCalculator(), kit.store, Duration.ofSeconds(30))
    private val missing = MissingHandlerCache(Clock.systemUTC(), Duration.ofMinutes(1))

    @AfterTest
    fun stop() {
        timer.shutdownNow()
    }

    private fun runner(factory: JobFactory?, listener: TravakoListener = recorder): JobRunner {
        val dispatcher = ListenerDispatcher(listOf(listener))
        val executor = RunExecutor(RunningJobs(), dispatcher, "r1", TimeoutWatch(timer))
        val resolver = JobResolver(registry, factory, missing)
        return JobRunner(Completions(kit.store, dispatcher), resolver, outcomes, executor)
    }

    private val classJob get() = kit.claim(JobSpec("job", "class:x.Y", EVERY_MINUTE, maxAttempts = 2))

    @Test
    fun `a factory that throws an Error fails the run and the Error is not swallowed`() {
        val factory = JobFactory { throw NotImplementedError("factory error") }
        runner(factory).run(classJob)
        val row = kit.store.find("c", "job")!!
        assertEquals(JobStatus.WAITING to 1, row.status to row.attempt)
        assertTrue(row.lastError!!.contains("factory error"))
    }

    @Test
    fun `a virtual machine error is stored as a failure and then rethrown`() {
        val factory = JobFactory { throw StackOverflowError() }
        assertFailsWith<StackOverflowError> { runner(factory).run(classJob) }
        assertEquals(1, kit.store.find("c", "job")!!.attempt)
    }

    @Test
    fun `an Error from a listener does not leave the job running`() {
        val broken = object : TravakoListener {
            override fun onSucceeded(ctx: io.arkitik.travako.JobContext, took: Duration) =
                throw NotImplementedError("listener error")
        }
        registry.register("h", Job { })
        runner(null, broken).run(kit.claim())
        assertEquals(JobStatus.WAITING, kit.store.find("c", "job")?.status)
    }
}
