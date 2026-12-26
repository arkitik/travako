package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** User Story 7: a real node fires every event, and a failing listener changes nothing about scheduling. */
internal class ListenerTest {
    private val recorder = Recorder()
    private val store = InMemoryStore()
    private var travako: Travako? = null

    @AfterTest
    fun stop() {
        travako?.close()
    }

    private fun node(store: TravakoStore = this.store, extra: io.arkitik.travako.TravakoListener? = null) =
        TravakoEngine.builder().cluster("c").store(store).runnerId("n1").workers(1)
            .config { pollMinInterval = Duration.ofMillis(10); pollMaxInterval = Duration.ofMillis(50) }
            .apply { extra?.let { listener(it) } }
            .listener(recorder)
            .jobFactory { null }
            .handler("ok", Job { })
            .handler("bad", Job { error("boom") })
            .build().also { travako = it; it.start() }

    private fun waitFor(event: String) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (recorder.events.none { it.startsWith(event) } && System.nanoTime() < end) Thread.sleep(10)
        assertTrue(recorder.events.any { it.startsWith(event) }, "no $event in ${recorder.events}")
    }

    private fun now() = Schedule.once(Instant.now())

    @Test
    fun `a successful run fires claimed started and succeeded in that order`() {
        node().schedule(jobSpec("a", "ok") { schedule(now()) })
        waitFor("succeeded:a")
        assertEquals(listOf("claimed:a", "started:a", "succeeded:a"), recorder.events.toList())
    }

    @Test
    fun `a failed run fires failed with the retry flag`() {
        node().schedule(jobSpec("a", "bad") { schedule(now()); maxAttempts(2); backoff(Duration.ofSeconds(60)) })
        waitFor("failed:a")
        assertTrue(recorder.events.contains("failed:a:boom:retry=true"))
    }

    @Test
    fun `a misfire under skip fires skipped`() {
        val late = Schedule.once(Instant.now().minusSeconds(600))
        node().schedule(jobSpec("a", "ok") { schedule(late); misfire(JobSpec.Misfire.Skip) })
        waitFor("skipped:a")
        assertEquals(listOf("skipped:a"), recorder.events.toList())
    }

    @Test
    fun `a class handler this node cannot resolve fires handler missing`() {
        node().schedule(jobSpec("a", "class:x.Missing") { schedule(now()) })
        waitFor("missing:a")
        assertEquals(listOf("missing:a:class:x.Missing"), recorder.events.take(1))
    }

    @Test
    fun `a job removed during its run fires lease lost`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val node = node()
        node.registerHandler("slow", Job { started.countDown(); release.await(10, TimeUnit.SECONDS) })
        node.schedule(jobSpec("a", "slow") { schedule(now()) })
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node.cancel("a")
        release.countDown()
        waitFor("leaseLost:a")
    }

    @Test
    fun `a failing store fires store error and the node keeps going`() {
        val failing = object : TravakoStore by store {
            override fun claimDue(request: ClaimRequest): ClaimResult = error("store down")
        }
        node(failing)
        waitFor("storeError:claimDue")
    }

    @Test
    fun `a throwing listener does not stop jobs from running or other listeners from hearing`() {
        val thrower = object : io.arkitik.travako.TravakoListener {
            override fun onClaimed(ctx: io.arkitik.travako.JobContext) = error("listener bug")
            override fun onSucceeded(ctx: io.arkitik.travako.JobContext, took: Duration) = error("listener bug")
        }
        val node = node(extra = thrower)
        node.schedule(jobSpec("a", "ok") { schedule(now()) })
        waitFor("succeeded:a")
        assertEquals(JobStatus.DONE, node.get("a")?.status)
    }
}
