package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.RunningRow
import org.slf4j.LoggerFactory
import java.time.Duration
import java.util.concurrent.atomic.AtomicBoolean

internal data class SweepStores(val runners: RunnerStore, val maintenance: MaintenanceStore)

internal data class SweepPorts(
    val running: RunningSource,
    val events: ListenerDispatcher,
    /** Tries again the outcomes the store could not take earlier (run.Completions). */
    val flush: Runnable = Runnable {},
)

/** It only sweeps when asked, so it is not planned in between. */
private val UNTIL_WOKEN: Duration = Duration.ofDays(1)

/**
 * What follows an answered heartbeat (design 7.1): tries the kept outcomes again, cancels runs whose lease was lost,
 * then reclaims expired leases of any node. Each step is tried on its own, so one failure does not skip the others.
 */
internal class LeaseSweep(
    private val stores: SweepStores,
    private val settings: HeartbeatSettings,
    private val ports: SweepPorts,
) : Loop {
    private val log = LoggerFactory.getLogger(LeaseSweep::class.java)
    private val due = AtomicBoolean()

    @Volatile
    private var handle: LoopHandle? = null

    fun attach(handle: LoopHandle) {
        this.handle = handle
    }

    /** Runs one sweep as soon as possible; requests made while one is running are served by a single further one. */
    fun request() {
        due.set(true)
        handle?.wake()
    }

    override fun tick(): Duration {
        if (due.getAndSet(false)) {
            step { ports.flush.run() }
            step { cancelLost() }
            step { reclaim() }
        }
        return UNTIL_WOKEN
    }

    // Suppressed on purpose: a store failure is reported and the next sweep tries again.
    @Suppress("TooGenericExceptionCaught")
    private fun step(action: () -> Unit) {
        try {
            action()
        } catch (e: Exception) {
            ports.events.onStoreError("heartbeat", e)
        }
    }

    private fun reclaim() {
        val reclaimed = stores.maintenance.reclaimExpired(settings.cluster)
        if (reclaimed > 0) log.info("Reclaimed {} jobs with an expired lease", reclaimed)
    }

    /**
     * Only runs in progress both before and after the read are judged: a run that started or ended meanwhile may
     * rightly be missing. A job created again under the key restarts its version, so only createdAt tells it from the
     * claimed one.
     */
    private fun cancelLost() {
        val before = ports.running.current()
        if (before.isEmpty()) return
        val held = stores.runners.runningOf(settings.cluster, settings.runnerId).toSet()
        val after = ports.running.current()
        before.filter { work -> after.any { it === work } }
            .filter { RunningRow(it.jobKey, it.fence, it.createdAt) !in held && it.loseLease() }
            .forEach {
                log.warn("Lease of job {} was lost; the run is cancelled", it.jobKey)
                ports.events.onLeaseLost(it)
            }
    }
}
