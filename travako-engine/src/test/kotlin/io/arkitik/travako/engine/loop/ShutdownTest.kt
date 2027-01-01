package io.arkitik.travako.engine.loop

import io.arkitik.travako.Job
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.HostName
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Once [hang] is set every store call of a shutdown waits for [release], like a database that stops answering. */
private class HungStore(private val inner: TravakoStore) : TravakoStore by inner {
    val release = CountDownLatch(1)

    @Volatile
    var hang = false

    private fun <T> answer(call: () -> T): T {
        if (hang) release.await()
        return call()
    }

    override fun claimDue(request: ClaimRequest) = answer { inner.claimDue(request) }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant) =
        answer { inner.heartbeat(cluster, runnerId, leaseUntil) }

    override fun deregisterRunner(cluster: String, runnerId: String) =
        answer { inner.deregisterRunner(cluster, runnerId) }
}

/** Graceful shutdown and restart (design 7.5), on real threads with short timeouts. */
internal class ShutdownTest {
    private val store = InMemoryStore()

    private fun node(shutdown: Duration, job: Job, store: TravakoStore = this.store): Travako = TravakoEngine.builder()
        .cluster("c").store(store).runnerId("n1").workers(2).handler("work", job)
        .config {
            pollMinInterval = Duration.ofMillis(10)
            pollMaxInterval = Duration.ofMillis(50)
            heartbeatInterval = Duration.ofMillis(50)
            lease = Duration.ofMillis(200)
            shutdownTimeout = shutdown
        }
        .build()

    private fun once() = jobSpec("j", "work") { schedule(Schedule.once(Instant.now())) }

    private fun waitFor(condition: () -> Boolean) {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
        assertTrue(condition())
    }

    @Test
    fun `close waits for a running job that finishes within the timeout`() {
        val started = CountDownLatch(1)
        val node = node(Duration.ofSeconds(5), Job { started.countDown(); Thread.sleep(300) })
        node.start()
        node.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node.close()
        assertEquals(JobStatus.DONE, store.find("c", "j")?.status)
    }

    @Test
    fun `a job that ignores shutdown is interrupted and handed back at once`() {
        val started = CountDownLatch(1)
        val interrupted = AtomicBoolean()
        val node = node(Duration.ofMillis(100), Job {
            started.countDown()
            try { Thread.sleep(60_000) } catch (e: InterruptedException) { interrupted.set(true); throw e }
        })
        node.start()
        node.schedule(once())
        assertTrue(started.await(10, TimeUnit.SECONDS))
        node.close()
        assertTrue(interrupted.get())
        val row = store.find("c", "j")!!
        assertEquals(JobStatus.WAITING, row.status)
        assertNull(row.owner)
        assertEquals(0, row.attempt)
    }

    @Test
    fun `a restart with the same runner id releases what the old process left running`() {
        val ran = CountDownLatch(1)
        node(Duration.ofSeconds(1), Job { }).also { it.schedule(once()) }
        store.registerRunner(RunnerInfo("c", "n1", HostName.local(), Instant.now(), "old"))
        store.claimDue(ClaimRequest("c", "n1", setOf("work"), emptySet(), emptySet(), 5, Duration.ofMinutes(10)))
        assertEquals(JobStatus.RUNNING, store.find("c", "j")?.status)
        val restarted = node(Duration.ofSeconds(1), Job { ran.countDown() })
        restarted.start()
        assertTrue(ran.await(10, TimeUnit.SECONDS))
        restarted.close()
    }

    @Test
    fun `close returns although the database does not answer`() {
        val hung = HungStore(store)
        val node = node(Duration.ofMillis(100), Job { }, hung)
        node.start()
        hung.hang = true
        Thread.sleep(200)
        val closing = Thread { node.close() }.apply { isDaemon = true; start() }
        closing.join(5_000)
        val closed = !closing.isAlive
        hung.release.countDown()
        assertTrue(closed, "close() still waits for the database")
    }

    @Test
    fun `close is idempotent and a node cannot be started twice`() {
        val node = node(Duration.ofMillis(100), Job { })
        node.start()
        assertFailsWith<IllegalStateException> { node.start() }
        node.close()
        node.close()
        waitFor { true }
    }

    @Test
    fun `a node closed before it was started cannot be started and registers nothing`() {
        val node = node(Duration.ofSeconds(1), Job { })
        node.close()
        assertFailsWith<IllegalStateException> { node.start() }
        assertFalse(store.heartbeat("c", "n1", Instant.now().plusSeconds(1)))
    }
}
