package io.arkitik.travako.spring

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Travako
import org.springframework.beans.factory.ObjectProvider
import java.time.Clock
import java.time.Duration
import java.time.Instant

private const val CLASS_PREFIX = "class:"
private val REFRESH: Duration = Duration.ofSeconds(30)

/**
 * WAITING jobs whose handler this node has not registered and cannot create from a class name (`resolves`, which does
 * not instantiate anything). The store leaves out the known handlers, so all of the 1,000 jobs that a listing returns
 * are candidates; more are not counted. Asked from the facade at most every 30 seconds so that a metrics scrape does
 * not become a store query. A failing store keeps the last value: a gauge must not throw.
 */
internal class OrphanCount(
    private val facade: ObjectProvider<Travako>,
    private val clock: Clock,
    private val resolves: (String) -> Boolean = { false },
) {
    @Volatile private var checkedAt: Instant = Instant.EPOCH

    @Volatile private var value: Int = 0

    fun count(): Int {
        val now = clock.instant()
        if (Duration.between(checkedAt, now) >= REFRESH) refresh(now)
        return value
    }

    // Suppressed on purpose: any failure of the store or the facade means "keep the last value", never a failed scrape.
    @Suppress("TooGenericExceptionCaught")
    private fun refresh(now: Instant) {
        val travako = facade.getIfAvailable() ?: return
        checkedAt = now
        try {
            val handlers = travako.handlers()
            val waiting = travako.list(JobFilter(status = setOf(JobStatus.WAITING), excludeHandlers = handlers))
            value = waiting.count { it.handler !in handlers && !resolvesByClass(it.handler) }
        } catch (_: RuntimeException) {
            // keep the last value
        }
    }

    private fun resolvesByClass(handler: String): Boolean =
        handler.startsWith(CLASS_PREFIX) && resolves(handler.removePrefix(CLASS_PREFIX))
}
