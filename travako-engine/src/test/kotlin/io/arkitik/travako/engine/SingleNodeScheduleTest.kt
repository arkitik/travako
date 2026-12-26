package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** User Story 1 on one real node: quickstart step 3, with short intervals so that it runs in seconds. */
internal class SingleNodeScheduleTest {
    private val runs = CopyOnWriteArrayList<JobContext>()
    private var travako: Travako? = null

    @AfterTest
    fun stop() {
        travako?.close()
    }

    private fun node(workers: Int = 2): Travako = TravakoEngine.builder()
        .cluster("c").store(InMemoryStore()).runnerId("n1").workers(workers)
        .config { pollMinInterval = Duration.ofMillis(10); pollMaxInterval = Duration.ofMillis(50) }
        .handler("work", Job { runs += it })
        .build().also { travako = it }

    private fun waitFor(count: Int, key: String) {
        val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (runs.count { it.jobKey == key } < count && System.nanoTime() < deadline) Thread.sleep(10)
        assertTrue(runs.count { it.jobKey == key } >= count, "job $key ran ${runs.count { it.jobKey == key }} times")
    }

    @Test
    fun `a once job runs one time at its time with its params and then is done`() {
        val node = node().also { it.start() }
        val at = Instant.now().plusMillis(200)
        node.schedule(jobSpec("once", "work") { schedule(Schedule.once(at)); params("a" to "1") })
        waitFor(1, "once")
        val ctx = runs.single()
        assertEquals(mapOf("a" to "1"), ctx.params)
        assertEquals(at, ctx.scheduledAt)
        assertEquals(1, ctx.attempt)
        Thread.sleep(200)
        assertEquals(1, runs.size)
        assertEquals(JobStatus.DONE, node.get("once")?.status)
    }

    @Test
    fun `a once job in the past is due immediately`() {
        val node = node().also { it.start() }
        node.schedule(jobSpec("past", "work") { schedule(Schedule.once(Instant.now().minusSeconds(3600))) })
        waitFor(1, "past")
    }

    @Test
    fun `a fixed rate job runs again and again`() {
        node().start()
        travako!!.schedule(jobSpec("rate", "work") { schedule(Schedule.every(Duration.ofMillis(100))) })
        waitFor(4, "rate")
    }

    @Test
    fun `a fixed delay job runs again after its delay`() {
        node().start()
        travako!!.schedule(jobSpec("delay", "work") { schedule(Schedule.afterEach(Duration.ofMillis(100))) })
        waitFor(3, "delay")
        val times = runs.map { it.scheduledAt }
        assertTrue(Duration.between(times[0], times[1]) >= Duration.ofMillis(100))
    }

    @Test
    fun `a cron job runs on its second boundaries`() {
        node().start()
        travako!!.schedule(jobSpec("cron", "work") { schedule(Schedule.cron("* * * * * *")) })
        waitFor(2, "cron")
        assertTrue(runs.all { it.scheduledAt.nano == 0 })
    }

    @Test
    fun `a job declared on the builder is synced at start and runs`() {
        val store = InMemoryStore()
        val declared = jobSpec("declared", "work") { schedule(Schedule.every(Duration.ofMillis(100))) }
        travako = TravakoEngine.builder().cluster("c").store(store).job(declared).handler("work", Job { runs += it })
            .config { pollMinInterval = Duration.ofMillis(10); pollMaxInterval = Duration.ofMillis(50) }.build()
        assertEquals(null, travako!!.get("declared"))
        travako!!.start()
        waitFor(1, "declared")
        assertEquals("work", travako!!.get("declared")?.handler)
    }

    @Test
    fun `facade operations work on a running node`() {
        val node = node().also { it.start() }
        val spec = jobSpec("p", "work") { schedule(Schedule.FixedRate(Duration.ofHours(1), Duration.ofHours(1))) }
        assertTrue(node.scheduleIfAbsent(spec))
        assertFalse(node.scheduleIfAbsent(spec))
        assertTrue(node.pause("p"))
        assertEquals(JobStatus.PAUSED, node.get("p")?.status)
        assertTrue(node.resume("p"))
        assertTrue(node.triggerNow("p"))
        waitFor(1, "p")
        assertEquals(1, node.updateParams("p", mapOf("x" to "y"))?.params?.size)
        assertTrue(node.reschedule("p", Schedule.every(Duration.ofHours(2))) != null)
        assertEquals(1, node.list().size)
        assertTrue(node.cancel("p"))
        assertFalse(node.cancel("p"))
    }

    @Test
    fun `a handler registered at runtime runs jobs scheduled for it`() {
        val node = node().also { it.start() }
        val latch = CountDownLatch(1)
        node.registerHandler("late") { latch.countDown() }
        node.schedule(jobSpec("l", "late") { schedule(Schedule.once(Instant.now())) })
        assertTrue(latch.await(10, TimeUnit.SECONDS))
        assertTrue(node.unregisterHandler("late"))
        assertFalse(node.unregisterHandler("late"))
    }

    @Test
    fun `a node never runs more jobs at once than it has workers`() {
        val node = node(workers = 1).also { it.start() }
        val running = java.util.concurrent.atomic.AtomicInteger()
        val peak = java.util.concurrent.atomic.AtomicInteger()
        node.registerHandler("slow") {
            peak.accumulateAndGet(running.incrementAndGet(), ::maxOf)
            Thread.sleep(50)
            running.decrementAndGet()
            runs += it
        }
        (1..3).forEach { node.schedule(jobSpec("s$it", "slow") { schedule(Schedule.once(Instant.now())) }) }
        waitFor(1, "s1")
        waitFor(1, "s3")
        assertEquals(1, peak.get())
    }
}
