package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.StoreClock
import org.slf4j.LoggerFactory
import java.time.Duration

/** How many waiting jobs the overdue scan looks at in one pass. */
internal const val OVERDUE_SCAN_LIMIT = 1000

internal data class HousekeepingStores(val maintenance: MaintenanceStore, val jobs: JobStore)

internal data class HousekeepingSettings(
    val cluster: String,
    val interval: Duration,
    val retainDone: Duration,
    val retainRunners: Duration,
    val overdueAfter: Duration,
    /** Declared jobs: a purged row would be created again at the next start, and a finished job would run again. */
    val keepJobs: Set<String> = emptySet(),
)

/**
 * The housekeeper (design 7.1): purges finished jobs and old runner rows, and warns about waiting jobs that are far
 * overdue (no node has claimed them: none has a live handler for them, or every worker is busy).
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
        attempt("purge") {
            val now = clock.now()
            val purged = stores.maintenance.purge(
                settings.cluster, now.minus(settings.retainDone), now.minus(settings.retainRunners), settings.keepJobs,
            )
            if (purged.jobsPurged + purged.runnersPurged > 0) log.info("Purged {}", purged)
        }
        attempt("overdueScan") { warnOverdue() }
        return settings.interval
    }

    // Suppressed on purpose: one failing step must not skip the other, and neither may stop the loop.
    @Suppress("TooGenericExceptionCaught")
    private fun attempt(operation: String, step: () -> Unit) {
        try {
            step()
        } catch (e: Exception) {
            events.onStoreError(operation, e)
        }
    }

    /**
     * Logs waiting jobs that are long overdue: no node claimed them, because none has a live handler for them or every
     * worker is busy. Looks at the first [OVERDUE_SCAN_LIMIT] waiting jobs only.
     */
    private fun warnOverdue() {
        val limit = clock.now().minus(settings.overdueAfter)
        stores.jobs.list(settings.cluster, JobFilter(status = setOf(JobStatus.WAITING), limit = OVERDUE_SCAN_LIMIT))
            .filter { it.nextFireAt?.isBefore(limit) == true }
            .forEach {
                log.warn(
                    "Job {} (handler {}) was due at {} and is unclaimed (no live handler or busy)",
                    it.spec.key, it.spec.handler, it.nextFireAt,
                )
            }
    }
}
