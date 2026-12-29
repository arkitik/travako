package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.REQUEST
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.run.RunContext
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.JobStatus
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class HeartbeatLoopTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val interval = Duration.ofSeconds(10)
    private val lease = Duration.ofSeconds(30)
    private val settings = HeartbeatSettings(CLUSTER, "r1", interval, lease)
    private val running = mutableListOf<RunningWork>()
    private val info = RunnerInfo(CLUSTER, "r1", "host", kit.clock.instant(), "test")

    private fun loop(runners: RunnerStore = kit.store) = HeartbeatLoop(
        HeartbeatStores(runners, kit.store, kit.store), kit.store, settings,
        HeartbeatPorts({ running.toList() }, { info }, ListenerDispatcher(listOf(recorder)), { Runnable {} }),
    )

    @Test
    fun `a beat extends the lease of a running job and returns the interval`() {
        kit.store.registerRunner(info)
        kit.claim()
        kit.clock.advance(Duration.ofSeconds(20))
        assertEquals(interval, loop().tick())
        assertEquals(kit.clock.instant().plus(lease), kit.store.find(CLUSTER, "job")?.leaseUntil)
    }

    @Test
    fun `an unknown runner is registered again`() {
        loop().tick()
        assertTrue(kit.store.heartbeat(CLUSTER, "r1", Instant.now()).runnerKnown)
    }

    @Test
    fun `expired leases of any node are reclaimed`() {
        kit.store.registerRunner(info)
        kit.store.upsertJob(NewJob(CLUSTER, spec(), kit.clock.instant()))
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
        kit.clock.advance(lease.plusSeconds(1))
        loop().tick()
        assertEquals(JobStatus.WAITING, kit.store.find(CLUSTER, "job")?.status)
    }

    @Test
    fun `a run whose lease was lost is cancelled and reported, a healthy run is not`() {
        kit.store.registerRunner(info)
        val lostClaim = kit.claim()
        val lost = RunContext(lostClaim, "r1")
        running += lost
        kit.clock.advance(lease.plusSeconds(1))
        kit.store.reclaimExpired(CLUSTER)
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
        val healthy = RunContext(kit.claim(spec("other")), "r1")
        running += healthy
        loop().tick()
        assertTrue(lost.isCancelled)
        assertFalse(healthy.isCancelled)
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `a store failure is reported and the beat goes on at the same interval`() {
        val failing = object : RunnerStore {
            override fun registerRunner(runner: RunnerInfo) = error("down")

            override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult =
                error("down")

            override fun deregisterRunner(cluster: String, runnerId: String): Int = error("down")
        }
        assertEquals(interval, loop(failing).tick())
        assertEquals(listOf("storeError:heartbeat"), recorder.events)
    }

    @Test
    fun `a lost lease is found even when another running job of this runner was extended`() {
        kit.store.registerRunner(info)
        val lost = RunContext(kit.claim(), "r1")
        running += lost
        kit.clock.advance(lease.plusSeconds(1))
        kit.store.reclaimExpired(CLUSTER)
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
        // A second job of this runner is claimed but not yet in the running list, so the store extends it as well.
        kit.claim(spec("other"))
        loop().tick()
        assertTrue(lost.isCancelled)
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `a run that ended while its row was read is not cancelled or reported`() {
        kit.store.registerRunner(info)
        val work = RunContext(kit.claim(), "r1")
        running += work
        kit.clock.advance(lease.plusSeconds(1))
        kit.store.reclaimExpired(CLUSTER)
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
        var calls = 0
        // The run is listed before and after the beat, and gone when the row has been read: it ended meanwhile.
        val ending = HeartbeatLoop(
            HeartbeatStores(kit.store, kit.store, kit.store), kit.store, settings,
            HeartbeatPorts(
                { if (++calls <= 2) listOf(work) else emptyList() }, { info }, ListenerDispatcher(listOf(recorder)),
                { Runnable {} },
            ),
        )
        ending.tick()
        assertFalse(work.isCancelled)
        assertEquals(emptyList(), recorder.events)
    }

    @Test
    fun `pending completions are flushed on every beat once the store answered the heartbeat`() {
        var flushed = 0
        val flushing = HeartbeatLoop(
            HeartbeatStores(kit.store, kit.store, kit.store), kit.store, settings,
            HeartbeatPorts({ running.toList() }, { info }, ListenerDispatcher(listOf(recorder)), { Runnable {} }) {
                flushed++
            },
        )
        flushing.tick()
        flushing.tick()
        assertEquals(2, flushed)
    }

    @Test
    fun `no flush happens in a beat where the heartbeat failed, so an outage cannot burn attempts`() {
        var flushed = 0
        val down = object : RunnerStore by kit.store {
            override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult =
                error("down")
        }
        val flushing = HeartbeatLoop(
            HeartbeatStores(down, kit.store, kit.store), kit.store, settings,
            HeartbeatPorts({ running.toList() }, { info }, ListenerDispatcher(listOf(recorder)), { Runnable {} }) {
                flushed++
            },
        )
        flushing.tick()
        assertEquals(0, flushed)
    }

    @Test
    fun `a lost run is reported once over several beats`() {
        kit.store.registerRunner(info)
        running += RunContext(kit.claim(), "r1")
        kit.store.deleteJob(CLUSTER, "job")
        val loop = loop()
        repeat(3) { loop.tick() }
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `only a heartbeat of a known runner renews`() {
        var renewed = 0
        val loop = HeartbeatLoop(
            HeartbeatStores(kit.store, kit.store, kit.store), kit.store, settings,
            HeartbeatPorts({ emptyList() }, { info }, ListenerDispatcher(listOf(recorder)), { Runnable { renewed++ } }),
        )
        loop.tick()
        assertEquals(0, renewed, "the runner was unknown, so no lease was extended")
        loop.tick()
        assertEquals(1, renewed)
    }

    @Test
    fun `the old run of a job created again on the same runner is cancelled and the new one is not`() {
        kit.store.registerRunner(info)
        val old = RunContext(kit.claim(), "r1")
        kit.store.deleteJob(CLUSTER, "job")
        kit.clock.advance(Duration.ofMillis(1))
        val new = RunContext(kit.claim(), "r1")
        assertEquals(old.fence, new.fence)
        running += listOf(old, new)
        loop().tick()
        assertTrue(old.isCancelled)
        assertFalse(new.isCancelled)
    }
}
