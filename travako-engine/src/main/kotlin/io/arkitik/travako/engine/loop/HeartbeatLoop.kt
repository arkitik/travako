package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Duration

internal data class HeartbeatStores(val runners: RunnerStore, val maintenance: MaintenanceStore, val jobs: JobStore)

internal data class HeartbeatSettings(
    val cluster: String,
    val runnerId: String,
    val interval: Duration,
    val lease: Duration,
)

internal data class HeartbeatPorts(
    val running: RunningSource,
    val runner: () -> RunnerInfo,
    val events: ListenerDispatcher,
    /** Called before a heartbeat is sent; the result is run once the store has extended the leases. */
    val beatSent: () -> Runnable,
    /** Tries again the outcomes the store could not take earlier (run.Completions); called once the store answered. */
    val flush: Runnable = Runnable {},
)

/**
 * The heartbeat loop (design 7.1): extends the leases of this node's running jobs, re-registers the runner if the
 * store forgot it, cancels runs whose lease was lost, then reclaims expired leases of any node.
 */
internal class HeartbeatLoop(
    private val stores: HeartbeatStores,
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
        val before = ports.running.current()
        val renewed = ports.beatSent()
        val result = stores.runners.heartbeat(settings.cluster, settings.runnerId, clock.now().plus(settings.lease))
        if (result.runnerKnown) {
            renewed.run()
        } else {
            log.warn("Runner {} was unknown to the store; registering again", settings.runnerId)
            stores.runners.registerRunner(ports.runner())
        }
        ports.flush.run()
        cancelLost(before)
        val reclaimed = stores.maintenance.reclaimExpired(settings.cluster)
        if (reclaimed > 0) log.info("Reclaimed {} jobs with an expired lease", reclaimed)
    }

    /**
     * Runs that were in progress before and after the beat are each checked against their row: the store extends every
     * running row of this runner, also rows not in the snapshot, so the count of extended leases proves nothing.
     */
    private fun cancelLost(before: List<RunningWork>) {
        val after = ports.running.current()
        val candidates = before.filter { work -> after.any { it === work } }
        if (candidates.isEmpty()) return
        candidates.filter { lost(it) && stillRunning(it) && it.loseLease() }.forEach {
            log.warn("Lease of job {} was lost; the run is cancelled", it.jobKey)
            ports.events.onLeaseLost(it)
        }
    }

    /** A run that ended while its row was read is not lost: it completed, so nothing is cancelled or reported. */
    private fun stillRunning(work: RunningWork): Boolean = ports.running.current().any { it === work }

    private fun lost(work: RunningWork): Boolean {
        val row = stores.jobs.find(settings.cluster, work.jobKey) ?: return true
        // A job created again under the key restarts its version, so only createdAt tells it from the claimed one.
        return row.owner != settings.runnerId || row.version != work.fence || row.createdAt != work.createdAt
    }
}
