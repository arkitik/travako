package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Duration

internal data class HousekeepingStores(val maintenance: MaintenanceStore, val jobs: JobStore)

internal data class HousekeepingSettings(
    val cluster: String,
    val interval: Duration,
    val retainDone: Duration,
    val retainRunners: Duration,
    val overdueAfter: Duration,
)

/**
 * The housekeeper (design 7.1): purges finished jobs and old runner rows, and warns about waiting jobs that are far
 * overdue, which means that no live node has their handler.
 */
internal class HousekeepingLoop(
    private val stores: HousekeepingStores,
    private val clock: StoreClock,
    private val settings: HousekeepingSettings,
    private val events: ListenerDispatcher,
) : Loop {
    private val log = LoggerFactory.getLogger(HousekeepingLoop::class.java)

    // Suppressed on purpose: housekeeping is best effort; a store failure is reported and retried next interval.
    @Suppress("TooGenericExceptionCaught")
    override fun tick(): Duration {
        try {
            val now = clock.now()
            val purged = stores.maintenance.purge(
                settings.cluster, now.minus(settings.retainDone), now.minus(settings.retainRunners),
            )
            if (purged.jobsPurged + purged.runnersPurged > 0) log.info("Purged {}", purged)
            warnOverdue()
        } catch (e: Exception) {
            events.onStoreError("purge", e)
        }
        return settings.interval
    }

    private fun warnOverdue() {
        val limit = clock.now().minus(settings.overdueAfter)
        stores.jobs.list(settings.cluster, JobFilter(status = setOf(JobStatus.WAITING)))
            .filter { it.nextFireAt?.isBefore(limit) == true }
            .forEach { log.warn("job {} has no live handler (waiting since {})", it.spec.key, it.nextFireAt) }
    }
}
