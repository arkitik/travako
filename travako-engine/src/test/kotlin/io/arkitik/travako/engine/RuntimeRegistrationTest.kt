package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.handler.ClassHandlers
import io.arkitik.travako.engine.handler.SampleJob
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
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** User Story 4 (SC-004): jobs and handlers are added, changed and removed on a running cluster. */
internal class RuntimeRegistrationTest {
    private val store = InMemoryStore()
    private val nodes = mutableListOf<Travako>()
    private val runs = CopyOnWriteArrayList<JobContext>()

    @AfterTest
    fun stop() = nodes.forEach { it.close() }

    private fun node(id: String, classes: Boolean = false, block: EngineBuilder.() -> Unit = {}) =
        TravakoEngine.builder().cluster("c").store(store).runnerId(id).workers(2)
            .config { pollMinInterval = Duration.ofMillis(10); pollMaxInterval = Duration.ofMillis(50) }
            .handler("work", Job { runs += it })
            .apply { if (classes) jobFactory(ClassHandlers.allow("io.arkitik.travako.engine.handler")) }
            .apply(block).build().also { nodes += it; it.start() }

    private fun waitUntil(seconds: Long = 10, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        return condition()
    }

    private fun ran(key: String) = runs.count { it.jobKey == key }

    @Test
    fun `a job scheduled on one node runs on the cluster within ten seconds of its due moment`() {
        val a = node("a")
        node("b")
        val due = Instant.now().plusMillis(300)
        a.schedule(jobSpec("late", "work") { schedule(Schedule.once(due)) })
        assertTrue(waitUntil { ran("late") == 1 })
        assertTrue(Duration.between(due, Instant.now()) < Duration.ofSeconds(10))
        assertTrue(runs.single().runnerId in setOf("a", "b"))
    }

    @Test
    fun `scheduleIfAbsent leaves an existing job untouched`() {
        val a = node("a")
        val far = Schedule.once(Instant.now().plusSeconds(3600))
        a.schedule(jobSpec("k", "work") { schedule(far); params("v" to "1") })
        val again = jobSpec("k", "work") { schedule(Schedule.once(Instant.now())); params("v" to "2") }
        assertFalse(a.scheduleIfAbsent(again))
        assertEquals(mapOf("v" to "1"), a.get("k")?.params)
        assertTrue(a.scheduleIfAbsent(jobSpec("new", "work") { schedule(far) }))
    }

    @Test
    fun `reschedule moves a far away job to now and updateParams reaches the next run`() {
        val a = node("a")
        a.schedule(jobSpec("k", "work") { schedule(Schedule.once(Instant.now().plusSeconds(3600))) })
        a.updateParams("k", mapOf("p" to "new"))
        a.reschedule("k", Schedule.once(Instant.now()))
        assertTrue(waitUntil { ran("k") == 1 })
        assertEquals(mapOf("p" to "new"), runs.single().params)
    }

    @Test
    fun `pause stops a job and resume lets it run`() {
        val a = node("a")
        a.schedule(jobSpec("k", "work") { schedule(Schedule.once(Instant.now().plusMillis(400))) })
        assertTrue(a.pause("k"))
        Thread.sleep(700)
        assertEquals(0, ran("k"))
        assertEquals(JobStatus.PAUSED, a.get("k")?.status)
        assertTrue(a.resume("k"))
        assertTrue(waitUntil { ran("k") == 1 })
    }

    @Test
    fun `triggerNow runs a far away job now`() {
        val a = node("a")
        a.schedule(jobSpec("k", "work") { schedule(Schedule.once(Instant.now().plusSeconds(3600))) })
        assertTrue(a.triggerNow("k"))
        assertTrue(waitUntil { ran("k") == 1 })
    }

    @Test
    fun `cancel removes a waiting job and a running job`() {
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val a = node("a") { handler("slow", Job { started.countDown(); release.await(10, TimeUnit.SECONDS) }) }
        a.schedule(jobSpec("w", "work") { schedule(Schedule.once(Instant.now().plusSeconds(3600))) })
        assertTrue(a.cancel("w"))
        assertNull(a.get("w"))
        a.schedule(jobSpec("r", "slow") { schedule(Schedule.once(Instant.now())) })
        assertTrue(started.await(10, TimeUnit.SECONDS))
        assertTrue(a.cancel("r"))
        assertNull(a.get("r"))
        release.countDown()
        Thread.sleep(200)
        assertNull(a.get("r"))
        assertFalse(a.cancel("r"))
    }

    @Test
    fun `registerHandler makes a job runnable and unregisterHandler stops this node from taking it`() {
        val a = node("a")
        a.schedule(jobSpec("k", "later") { schedule(Schedule.every(Duration.ofMillis(100))) })
        Thread.sleep(400)
        assertEquals(0, ran("k"))
        a.registerHandler("later", Job { runs += it })
        assertTrue("later" in a.handlers())
        assertTrue(waitUntil { ran("k") >= 1 })
        assertTrue(a.unregisterHandler("later"))
        assertFalse("later" in a.handlers())
        Thread.sleep(300)
        val seen = ran("k")
        Thread.sleep(400)
        assertEquals(seen, ran("k"))
    }

    @Test
    fun `a class handler released by a node that cannot resolve it is run by the other`() {
        val missing = Recorder()
        val a = node("a", classes = false) { listener(missing) }
        val handler = "class:" + SampleJob::class.java.name
        node("b", classes = true)
        a.schedule(jobSpec("cls", handler) { schedule(Schedule.once(Instant.now())) })
        assertTrue(waitUntil { a.get("cls")?.status == JobStatus.DONE })
        assertEquals(JobStatus.DONE, a.get("cls")?.status)
    }

    @Test
    fun `start says what the node will run and close says it stopped`() {
        val logged = captureLogs {
            // Due in an hour, so no run is in progress when the node closes.
            val later = Schedule.once(Instant.now().plus(Duration.ofHours(1)))
            node("a") { job(jobSpec("declared", "work") { schedule(later) }) }.close()
        }.map { it.formattedMessage }
        val started = logged.single { it.startsWith("Travako runner a started in cluster c") }
        listOf("InMemoryStore", "handlers [work]", "1 declared jobs", "2 workers", "lease PT30S")
            .forEach { assertTrue(started.contains(it), "$it missing in: $started") }
        assertTrue("Travako runner a stopping, 0 jobs running" in logged)
        assertTrue("Travako runner a stopped" in logged)
    }
}
