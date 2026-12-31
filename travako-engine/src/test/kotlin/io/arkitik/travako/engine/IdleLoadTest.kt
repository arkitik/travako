package io.arkitik.travako.engine

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.loop.HandlerSet
import io.arkitik.travako.engine.loop.HeartbeatLoop
import io.arkitik.travako.engine.loop.HeartbeatPorts
import io.arkitik.travako.engine.loop.HeartbeatSettings
import io.arkitik.travako.engine.loop.LeaseSweep
import io.arkitik.travako.engine.loop.SweepPorts
import io.arkitik.travako.engine.loop.SweepStores
import io.arkitik.travako.engine.loop.HousekeepingLoop
import io.arkitik.travako.engine.loop.HousekeepingSettings
import io.arkitik.travako.engine.loop.HousekeepingStores
import io.arkitik.travako.engine.loop.LoopScheduler
import io.arkitik.travako.engine.loop.ManualScheduler
import io.arkitik.travako.engine.loop.PollLoop
import io.arkitik.travako.engine.loop.PollPorts
import io.arkitik.travako.engine.loop.PollSettings
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A store that counts the calls the loops make, per operation. */
private class CountingStore(private val inner: TravakoStore) : TravakoStore by inner {
    val calls = ConcurrentHashMap<String, AtomicInteger>()

    private fun count(operation: String) = calls.computeIfAbsent(operation) { AtomicInteger() }.incrementAndGet()

    fun total() = calls.values.sumOf { it.get() }

    fun of(operation: String) = calls[operation]?.get() ?: 0

    override fun claimDue(request: ClaimRequest): ClaimResult = inner.claimDue(request).also { count("poll") }

    override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult =
        inner.heartbeat(cluster, runnerId, leaseUntil).also { count("heartbeat") }

    override fun reclaimExpired(cluster: String): Int = inner.reclaimExpired(cluster).also { count("reclaim") }

    override fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant, keepJobs: Set<String>) =
        inner.purge(cluster, doneBefore, runnersBefore, keepJobs).also { count("purge") }
}

/** SC-005: an idle node with default settings makes at most 25 store requests a minute (about 24). */
internal class IdleLoadTest {
    private val clock = MutableClock()
    private val store = CountingStore(InMemoryStore(clock))
    private val manual = ManualScheduler(clock)
    private val config = EngineConfig()

    private val events = ListenerDispatcher(emptyList())
    private val info = RunnerInfo("c", "r1", "host", clock.instant(), "test", config.lease)

    private fun startLoops() {
        val scheduler = LoopScheduler(manual)
        val sweep = LeaseSweep(SweepStores(store, store), settings, SweepPorts({ emptyList() }, events))
        sweep.attach(scheduler.start(sweep))
        scheduler.start(heartbeat(sweep))
        scheduler.start(housekeeping())
        scheduler.start(poll())
    }

    private val settings = HeartbeatSettings("c", "r1", config.heartbeatInterval, config.lease)

    private fun heartbeat(sweep: LeaseSweep) =
        HeartbeatLoop(store, store, settings, HeartbeatPorts({ info }, events, { Runnable {} }, sweep::request))

    private fun housekeeping() = HousekeepingLoop(
        HousekeepingStores(store, store), store,
        HousekeepingSettings(
            "c", config.housekeepingInterval, config.retainDone, config.retainRunners, config.lease.multipliedBy(2),
        ),
        events,
    )

    private fun poll() = PollLoop(
        store, store,
        PollSettings("c", "r1", config.lease, 4, config.pollMinInterval, config.pollMaxInterval),
        PollPorts({ HandlerSet(setOf("h"), emptySet(), emptySet()) }, { 4 }, { _, _ -> }, events),
    )

    @Test
    fun `an idle node makes at most 25 store requests in a steady minute`() {
        store.registerRunner(info)
        startLoops()
        manual.advance(Duration.ofSeconds(1))
        store.calls.clear()
        manual.advance(Duration.ofMinutes(1))
        println("idle requests per minute: ${store.calls}")
        assertTrue(store.total() <= 25, "idle node made ${store.total()} requests: ${store.calls}")
        assertEquals(0, store.of("purge"))
        assertTrue(store.of("poll") in 11..13)
        assertEquals(store.of("heartbeat"), store.of("reclaim"))
    }

    @Test
    fun `an hour of idling stays within the same rate`() {
        startLoops()
        manual.advance(Duration.ofHours(1))
        assertTrue(store.total() <= 25 * 60 + 5, "an idle hour took ${store.total()} requests")
    }
}
