package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.REQUEST
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.run.RunContext
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.RunningRow
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

private class CountingRunners(private val inner: RunnerStore) : RunnerStore by inner {
    var reads = 0

    override fun runningOf(cluster: String, runnerId: String): List<RunningRow> {
        reads++
        return inner.runningOf(cluster, runnerId)
    }
}

internal class LeaseSweepTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val lease = Duration.ofSeconds(30)
    private val settings = HeartbeatSettings(CLUSTER, "r1", Duration.ofSeconds(10), lease)
    private val running = mutableListOf<RunningWork>()
    private var flushed = 0

    private fun sweep(runners: RunnerStore = kit.store, source: RunningSource = RunningSource { running.toList() }) =
        LeaseSweep(
            SweepStores(runners, kit.store),
            settings,
            SweepPorts(source, ListenerDispatcher(listOf(recorder))) { flushed++ },
        )

    private fun LeaseSweep.run() {
        request()
        tick()
    }

    /** Lets the lease of the first claim expire and gives the job to another node. */
    private fun takeOver() {
        kit.clock.advance(lease.plusSeconds(1))
        kit.store.reclaimExpired(CLUSTER)
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
    }

    private fun dueJobOfAnotherNode() {
        kit.store.upsertJob(NewJob(CLUSTER, spec(), kit.clock.instant()))
        kit.store.claimDue(REQUEST.copy(runnerId = "r2"))
        kit.clock.advance(lease.plusSeconds(1))
    }

    @Test
    fun `nothing is done until a sweep is requested, and one request gives one sweep`() {
        val sweep = sweep()
        sweep.tick()
        assertEquals(0, flushed)
        sweep.run()
        sweep.tick()
        assertEquals(1, flushed)
    }

    @Test
    fun `expired leases of any node are reclaimed`() {
        dueJobOfAnotherNode()
        sweep().run()
        assertEquals(JobStatus.WAITING, kit.store.find(CLUSTER, "job")?.status)
    }

    @Test
    fun `the running jobs are read once, however many run`() {
        running += RunContext(kit.claim(), "r1")
        running += RunContext(kit.claim(spec("other")), "r1")
        running += RunContext(kit.claim(spec("third")), "r1")
        val runners = CountingRunners(kit.store)
        sweep(runners).run()
        assertEquals(1, runners.reads)
        assertEquals(emptyList(), recorder.events)
    }

    @Test
    fun `a failed read of the running jobs is reported and the leases are still reclaimed`() {
        running += RunContext(kit.claim(spec("mine")), "r1")
        dueJobOfAnotherNode()
        val failing = object : RunnerStore by kit.store {
            override fun runningOf(cluster: String, runnerId: String): List<RunningRow> = error("down")
        }
        sweep(failing).run()
        assertEquals(listOf("storeError:heartbeat"), recorder.events)
        assertEquals(JobStatus.WAITING, kit.store.find(CLUSTER, "job")?.status)
    }

    @Test
    fun `a run whose lease was lost is cancelled and reported, a healthy run is not`() {
        val lost = RunContext(kit.claim(), "r1")
        running += lost
        takeOver()
        val healthy = RunContext(kit.claim(spec("other")), "r1")
        running += healthy
        sweep().run()
        assertTrue(lost.isCancelled)
        assertFalse(healthy.isCancelled)
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `a run that ended while the rows were read is not cancelled or reported`() {
        val work = RunContext(kit.claim(), "r1")
        takeOver()
        var calls = 0
        // The run is listed before the read, and gone after it: it ended meanwhile.
        sweep(source = { if (++calls == 1) listOf(work) else emptyList() }).run()
        assertFalse(work.isCancelled)
        assertEquals(emptyList(), recorder.events)
    }

    @Test
    fun `a lost run is reported once over several sweeps`() {
        running += RunContext(kit.claim(), "r1")
        kit.store.deleteJob(CLUSTER, "job")
        val sweep = sweep()
        repeat(3) { sweep.run() }
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `the old run of a job created again on the same runner is cancelled and the new one is not`() {
        val old = RunContext(kit.claim(), "r1")
        kit.store.deleteJob(CLUSTER, "job")
        kit.clock.advance(Duration.ofMillis(1))
        val new = RunContext(kit.claim(), "r1")
        assertEquals(old.fence, new.fence)
        running += listOf(old, new)
        sweep().run()
        assertTrue(old.isCancelled)
        assertFalse(new.isCancelled)
    }
}
