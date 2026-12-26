package io.arkitik.travako.engine

import io.arkitik.travako.Schedule
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.PurgeResult
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CountDownLatch
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertTrue

/** A store whose claim and purge hang, like a database that stops answering. */
private class HangingStore(private val inner: TravakoStore, private val release: CountDownLatch) :
    TravakoStore by inner {
    val heartbeats = AtomicInteger()

    override fun claimDue(request: ClaimRequest): ClaimResult {
        release.await()
        return inner.claimDue(request)
    }

    override fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant): PurgeResult {
        release.await()
        return inner.purge(cluster, doneBefore, runnersBefore)
    }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant) =
        inner.heartbeat(cluster, runnerId, leaseUntil).also { heartbeats.incrementAndGet() }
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
}
