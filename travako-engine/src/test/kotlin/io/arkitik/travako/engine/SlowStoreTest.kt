package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.store.PurgeResult
import io.arkitik.travako.store.RunningRow
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A store whose claim and purge hang, like a database that stops answering. */
private class HangingStore(private val inner: TravakoStore, private val release: CountDownLatch) :
    TravakoStore by inner {
    val heartbeats = AtomicInteger()

    override fun claimDue(request: ClaimRequest): ClaimResult {
        release.await()
        return inner.claimDue(request)
    }

    override fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant, keepJobs: Set<String>):
        PurgeResult {
        release.await()
        return inner.purge(cluster, doneBefore, runnersBefore, keepJobs)
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant) =
        inner.heartbeat(cluster, runnerId, leaseUntil).also { heartbeats.incrementAndGet() }
}

/** Every loop's store call hangs once [hang] is set. */
private class AllHangingStore(private val inner: TravakoStore, private val release: CountDownLatch) :
    TravakoStore by inner {
    @Volatile
    var hang = false

    private fun block() {
        if (hang) release.await()
    }

    override fun claimDue(request: ClaimRequest): ClaimResult {
        block()
        return inner.claimDue(request)
    }

    override fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant, keepJobs: Set<String>):
        PurgeResult {
        block()
        return inner.purge(cluster, doneBefore, runnersBefore, keepJobs)
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult {
        block()
        return inner.heartbeat(cluster, runnerId, leaseUntil)
    }
}

/** A store that answers the heartbeat at once but takes [delay] for the rest of the lease work. */
private class SlowLeaseWorkStore(private val inner: TravakoStore, private val delay: Duration) : TravakoStore by inner {
    override fun runningOf(cluster: String, runnerId: String): List<RunningRow> {
        Thread.sleep(delay.toMillis())
        return inner.runningOf(cluster, runnerId)
    }

    override fun reclaimExpired(cluster: String): Int {
        Thread.sleep(delay.toMillis())
        return inner.reclaimExpired(cluster)
    }
}

/** A hung poll and a hung housekeeping must not stop the heartbeat, or leases expire and jobs run twice. */
internal class SlowStoreTest {
    private val release = CountDownLatch(1)
    private val store = HangingStore(InMemoryStore(), release)

    @AfterTest
    fun free() {
        release.countDown()
    }

    // The hung store is freed before the node closes, or a failed assertion would hang the close as well.
    private fun checkBeats(message: String, action: () -> Unit) {
        val before = store.heartbeats.get()
        action()
        val beats = store.heartbeats.get() - before
        release.countDown()
        assertTrue(beats >= 10, "only $beats heartbeats in a second $message")
    }

    private fun node() = TravakoEngine.builder().cluster("c").store(store).runnerId("n1").workers(1)
        .config {
            pollMinInterval = Duration.ofMillis(10)
            pollMaxInterval = Duration.ofMillis(20)
            heartbeatInterval = Duration.ofMillis(50)
            housekeepingInterval = Duration.ofMillis(20)
            lease = Duration.ofSeconds(1)
        }
        .build()

    @Test
    fun `the heartbeat keeps its rhythm while the poll and the housekeeping are stuck in the store`() {
        node().use {
            it.start()
            Thread.sleep(300)
            checkBeats("while poll and housekeeping were stuck") { Thread.sleep(1000) }
        }
    }

    @Test
    fun `wakes while the poll is stuck do not take the threads of the heartbeat`() {
        node().use {
            it.start()
            Thread.sleep(200)
            repeat(6) { n -> it.schedule(jobSpec("j$n", "h") { schedule(Schedule.every(Duration.ofHours(1))) }) }
            checkBeats("after six wakes of a stuck poll") { Thread.sleep(1000) }
        }
    }

    private fun waitingForCancel(hung: AllHangingStore, sawCancel: CountDownLatch) = Job { ctx ->
        hung.hang = true
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!ctx.isCancelled && System.nanoTime() < end) Thread.sleep(5)
        if (ctx.isCancelled) sawCancel.countDown()
    }

    private fun shortLease(hung: TravakoStore, job: Job) =
        TravakoEngine.builder().cluster("c").store(hung).runnerId("n1").workers(1).handler("h", job)
            .config {
                pollMinInterval = Duration.ofMillis(10)
                pollMaxInterval = Duration.ofMillis(20)
                heartbeatInterval = Duration.ofMillis(50)
                housekeepingInterval = Duration.ofMillis(20)
                lease = Duration.ofMillis(400)
            }
            .build()

    @Test
    fun `a running job is cancelled although every other loop hangs in the store`() {
        val hung = AllHangingStore(InMemoryStore(), release)
        val sawCancel = CountDownLatch(1)
        shortLease(hung, waitingForCancel(hung, sawCancel)).use {
            it.start()
            it.schedule(jobSpec("j", "h") { schedule(Schedule.once(Instant.now())) })
            val told = sawCancel.await(5, TimeUnit.SECONDS)
            release.countDown()
            assertTrue(told, "the job was never told to stop")
        }
    }

    private fun runToEnd(store: TravakoStore, job: Job, ran: CountDownLatch) =
        TravakoEngine.builder().cluster("c").store(store).runnerId("n1").workers(1).handler("h", job)
            .config {
                pollMinInterval = Duration.ofMillis(10)
                pollMaxInterval = Duration.ofMillis(20)
                heartbeatInterval = Duration.ofMillis(100)
                lease = Duration.ofMillis(600)
            }
            .build().use {
                it.start()
                it.schedule(jobSpec("j", "h") { schedule(Schedule.once(Instant.now())) })
                assertTrue(ran.await(10, TimeUnit.SECONDS), "the job did not run")
            }

    @Test
    fun `slow lease work after a heartbeat does not get a healthy job cancelled`() {
        val cancelled = AtomicInteger()
        val ran = CountDownLatch(1)
        val long = Job { ctx ->
            Thread.sleep(1500)
            if (ctx.isCancelled) cancelled.incrementAndGet()
            ran.countDown()
        }
        runToEnd(SlowLeaseWorkStore(InMemoryStore(), Duration.ofMillis(900)), long, ran)
        assertEquals(0, cancelled.get(), "a healthy job was cancelled")
    }
}
