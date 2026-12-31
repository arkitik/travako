package io.arkitik.travako.engine

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import io.arkitik.travako.store.tck.MutableClock
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Proxy
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** A store view of one node that can be cut off (a crash or a lost connection) and can report another host. */
private class NodeStore(val inner: TravakoStore, val host: String? = null) {
    @Volatile
    var down = false

    val store: TravakoStore = Proxy.newProxyInstance(
        TravakoStore::class.java.classLoader, arrayOf(TravakoStore::class.java),
    ) { _, method, args ->
        check(!down) { "node is cut off" }
        val actual = arrayOfNulls<Any?>(args.orEmpty().size)
        args?.forEachIndexed { i, arg -> actual[i] = arg }
        if (host != null && method.name == "registerRunner") actual[0] = (actual[0] as RunnerInfo).copy(host = host)
        try {
            method.invoke(inner, *actual)
        } catch (e: InvocationTargetException) {
            throw e.cause ?: e
        }
    } as TravakoStore
}

/** User Story 3 with several nodes: crash recovery, graceful hand-over, stale results, clock skew, duplicate ids. */
internal class MultiEngineRecoveryTest {
    private val shared = InMemoryStore()
    private val nodes = mutableListOf<Travako>()
    private val ranOn = CopyOnWriteArrayList<String>()
    private val release = CountDownLatch(1)
    private val recorder = Recorder()

    @AfterTest
    fun stop() {
        release.countDown()
        nodes.forEach { it.close() }
    }

    private var lease: Duration = Duration.ofMillis(400)

    private fun builder(id: String, store: TravakoStore, job: Job): EngineBuilder =
        TravakoEngine.builder().cluster("c").store(store).runnerId(id).workers(2).handler("work", job)
            .listener(recorder)
            .config {
                pollMinInterval = Duration.ofMillis(10)
                pollMaxInterval = Duration.ofMillis(40)
                heartbeatInterval = Duration.ofMillis(50)
                lease = this@MultiEngineRecoveryTest.lease
                shutdownTimeout = Duration.ofMillis(100)
            }

    private fun node(id: String, store: TravakoStore, job: Job): Travako =
        builder(id, store, job).build().also { nodes += it }

    private fun recording(id: String) = Job { ctx: JobContext -> ranOn += "$id:${ctx.attempt}" }

    private fun blocking(started: CountDownLatch) = Job {
        started.countDown()
        release.await(60, TimeUnit.SECONDS)
    }

    private fun once() = jobSpec("j", "work") { schedule(Schedule.once(Instant.now())) }

    private fun waitFor(seconds: Long, condition: () -> Boolean): Boolean {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(seconds)
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        return condition()
    }

    @Test
    fun killedNodeIsRecoveredWithin40Seconds() {
        val started = CountDownLatch(1)
        val a = NodeStore(shared)
        val nodeA = node("a", a.store, blocking(started)).also { it.start() }
        nodeA.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node("b", shared, recording("b")).start()
        val killedAt = System.nanoTime()
        a.down = true
        assertTrue(waitFor(10) { ranOn.contains("b:1") })
        val recovery = Duration.ofNanos(System.nanoTime() - killedAt)
        assertTrue(recovery < Duration.ofSeconds(3), "recovered after $recovery (lease 400 ms + heartbeat 50 ms)")
    }

    @Test
    fun gracefulCloseHandsBackImmediately() {
        lease = Duration.ofSeconds(20)
        val started = CountDownLatch(1)
        val nodeA = node("a", shared, Job { started.countDown(); Thread.sleep(60_000) })
        nodeA.start()
        nodeA.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node("b", shared, recording("b")).start()
        nodeA.close()
        assertTrue(waitFor(5) { ranOn.contains("b:1") }, "handed back long before the 20 s lease")
    }

    @Test
    fun staleOwnerResultIsDiscarded() {
        val started = CountDownLatch(1)
        lease = Duration.ofMillis(300)
        val a = NodeStore(shared)
        val nodeA = node("a", a.store, blocking(started)).also { it.start() }
        nodeA.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node("b", shared, recording("b")).start()
        a.down = true
        assertTrue(waitFor(10) { shared.find("c", "j")?.status == JobStatus.DONE })
        a.down = false
        release.countDown()
        // Once from the lease watch while cut off, and once more when the refused result shows the run is over.
        assertTrue(waitFor(10) { recorder.events.count { it == "leaseLost:j" } == 2 })
        assertEquals(JobStatus.DONE, shared.find("c", "j")?.status)
        assertEquals(listOf("b:1"), ranOn.toList())
    }

    private fun polling(started: CountDownLatch, sawCancel: CountDownLatch) = Job { ctx: JobContext ->
        started.countDown()
        if (waitFor(10) { ctx.isCancelled }) sawCancel.countDown()
    }

    @Test
    fun aNodeCutOffForLongerThanTheLeaseCancelsItsRunningJob() {
        val started = CountDownLatch(1)
        val sawCancel = CountDownLatch(1)
        val a = NodeStore(shared)
        val nodeA = node("a", a.store, polling(started, sawCancel)).also { it.start() }
        nodeA.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        a.down = true
        assertTrue(sawCancel.await(5, TimeUnit.SECONDS), "the job was never told to stop")
        assertTrue(waitFor(5) { recorder.events.contains("leaseLost:j") }, "the listener was never told")
        a.down = false
    }

    @Test
    fun aHealthyNodeNeverCancelsAJobThatOutlivesItsLease() {
        val cancelled = CountDownLatch(1)
        val done = CountDownLatch(1)
        val nodeA = node("a", shared, Job { ctx: JobContext ->
            if (waitFor(2) { ctx.isCancelled }) cancelled.countDown()
            done.countDown()
        })
        nodeA.start()
        nodeA.schedule(once())
        assertTrue(done.await(10, TimeUnit.SECONDS))
        assertEquals(1, cancelled.count)
        assertTrue(waitFor(5) { shared.find("c", "j")?.status == JobStatus.DONE })
        assertEquals(0, recorder.events.count { it == "leaseLost:j" })
    }

    @Test
    fun skewedNodeClockChangesNothing() {
        val skewed = MutableClock(Instant.now().plus(Duration.ofMinutes(10)))
        val skewedNode = builder("s", shared, Job { ranOn += "s"; Thread.sleep(600) }).clock(skewed).build()
        nodes += skewedNode
        skewedNode.start()
        skewedNode.schedule(jobSpec("j", "work") { schedule(Schedule.once(Instant.now().plusMillis(100))) })
        assertTrue(waitFor(5) { ranOn.isNotEmpty() }, "due time comes from the store, not the node's clock")
        Thread.sleep(1200)
        assertEquals(listOf("s"), ranOn.toList(), "the lease was kept alive by heartbeats; no second run")
    }

    @Test
    fun duplicateRunnerIdIsRejected() {
        lease = Duration.ofSeconds(20)
        node("dup", NodeStore(shared, "hostA").store, recording("x")).start()
        val other = node("dup", NodeStore(shared, "hostB").store, recording("y"))
        assertFailsWith<DuplicateRunnerId> { other.start() }
        node("dup", NodeStore(shared, "hostA").store, recording("z")).start()
    }
}
