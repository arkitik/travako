package io.arkitik.travako.engine.loop

import io.arkitik.travako.TravakoListener
import io.arkitik.travako.JobContext
import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.run.RunContext
import io.arkitik.travako.engine.spec
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Lease 30 s and heartbeat 10 s, so a run is cancelled 25 s after the last renewal. */
internal class LeaseWatchTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private var now = 0L
    private val running = mutableListOf<RunningWork>()
    private val settings = HeartbeatSettings(CLUSTER, "r1", Duration.ofSeconds(10), Duration.ofSeconds(30))
    private val watch = watch(recorder)

    private fun watch(listener: TravakoListener) =
        LeaseWatch({ running.toList() }, ListenerDispatcher(listOf(listener)), settings) { now }

    private fun run(key: String = "job", leasedAt: Long = now) =
        RunContext(kit.claim(spec(key)), "r1", leasedAt).also { running += it }

    private fun at(millis: Long) {
        now = Duration.ofMillis(millis).toNanos()
    }

    @Test
    fun `a run is cancelled once no heartbeat succeeded for the lease less half a heartbeat`() {
        val work = run()
        at(24_900)
        assertEquals(Duration.ofSeconds(1), watch.tick())
        assertFalse(work.isLeaseLost)
        at(25_000)
        watch.tick()
        watch.tick()
        assertTrue(work.isLeaseLost)
        assertEquals(listOf("leaseLost:job"), recorder.events)
    }

    @Test
    fun `a successful beat starts the count again from when it was sent`() {
        val work = run()
        at(20_000)
        val renewed = watch.beatSent()
        at(22_000)
        renewed.run()
        at(44_900)
        watch.tick()
        assertFalse(work.isLeaseLost)
        at(45_000)
        watch.tick()
        assertTrue(work.isLeaseLost)
    }

    @Test
    fun `a beat that never returned changes nothing`() {
        val work = run()
        at(20_000)
        watch.beatSent()
        at(25_000)
        watch.tick()
        assertTrue(work.isLeaseLost)
    }

    @Test
    fun `a run claimed after the last good beat gets its own time from the claim request`() {
        at(100_000)
        val work = run(leasedAt = Duration.ofMillis(90_000).toNanos())
        at(114_900)
        watch.tick()
        assertFalse(work.isLeaseLost)
        at(115_000)
        watch.tick()
        assertTrue(work.isLeaseLost)
    }

    @Test
    fun `every expired run is cancelled before the first listener is called`() {
        val runs = listOf(run("a"), run("b"))
        val seen = mutableListOf<Boolean>()
        val checking = watch(object : TravakoListener {
            override fun onLeaseLost(ctx: JobContext) {
                seen += runs.all { it.isLeaseLost }
            }
        })
        at(25_000)
        checking.tick()
        assertEquals(listOf(true, true), seen)
    }
}
