package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Duration

internal data class HeartbeatSettings(
    val cluster: String,
    val runnerId: String,
    val interval: Duration,
    val lease: Duration,
)

internal data class HeartbeatPorts(
    val runner: () -> RunnerInfo,
    val events: ListenerDispatcher,
    /** Called before a heartbeat is sent; the result is run once the store has extended the leases. */
    val beatSent: () -> Runnable,
    /** Asks for the rest of the lease work; called only once the store answered the heartbeat. */
    val sweep: Runnable = Runnable {},
)

/**
 * The heartbeat loop (design 7.1): extends the leases of this node's running jobs and re-registers the runner if the
 * store forgot it. It does nothing else, so that no slow read or write delays the next heartbeat; [LeaseSweep] does
 * the rest, on its own loop.
 */
internal class HeartbeatLoop(
    private val runners: RunnerStore,
    private val clock: StoreClock,
    private val settings: HeartbeatSettings,
    private val ports: HeartbeatPorts,
) : Loop {
    private val log = LoggerFactory.getLogger(HeartbeatLoop::class.java)

    // Suppressed on purpose: a store failure must never stop the heartbeat; the next tick tries again.
    @Suppress("TooGenericExceptionCaught")
    override fun tick(): Duration {
        try {
            beat()
        } catch (e: Exception) {
            ports.events.onStoreError("heartbeat", e)
        }
        return settings.interval
    }

    private fun beat() {
        val renewed = ports.beatSent()
        val result = runners.heartbeat(settings.cluster, settings.runnerId, clock.now().plus(settings.lease))
        if (result.runnerKnown) {
            renewed.run()
        } else {
            log.warn("Runner {} was unknown to the store; registering again", settings.runnerId)
            runners.registerRunner(ports.runner())
        }
        ports.sweep.run()
    }
}
