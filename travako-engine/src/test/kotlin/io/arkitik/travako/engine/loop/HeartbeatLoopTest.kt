package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.HeartbeatResult
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

internal class HeartbeatLoopTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val interval = Duration.ofSeconds(10)
    private val lease = Duration.ofSeconds(30)
    private val settings = HeartbeatSettings(CLUSTER, "r1", interval, lease)
    private val info = RunnerInfo(CLUSTER, "r1", "host", kit.clock.instant(), "test")
    private var renewed = 0
    private var sweeps = 0

    private fun loop(runners: RunnerStore = kit.store) = HeartbeatLoop(
        runners, kit.store, settings,
        HeartbeatPorts({ info }, ListenerDispatcher(listOf(recorder)), { Runnable { renewed++ } }) { sweeps++ },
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
    fun `only a heartbeat of a known runner renews, and every answered one asks for a sweep`() {
        val loop = loop()
        loop.tick()
        assertEquals(0, renewed, "the runner was unknown, so no lease was extended")
        loop.tick()
        assertEquals(1, renewed)
        assertEquals(2, sweeps)
    }

    @Test
    fun `a failed heartbeat is reported and asks for no sweep, so an outage cannot burn attempts`() {
        val down = object : RunnerStore by kit.store {
            override fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult =
                error("down")
        }
        assertEquals(interval, loop(down).tick())
        assertEquals(listOf("storeError:heartbeat"), recorder.events)
        assertEquals(0, sweeps)
    }
}
