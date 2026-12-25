package io.arkitik.travako.spring

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Travako
import org.springframework.beans.factory.ObjectProvider
import java.time.Clock
import java.time.Duration
import java.time.Instant

private val REFRESH: Duration = Duration.ofSeconds(30)

/**
 * WAITING jobs whose handler this node has not registered (up to the 1,000 that a listing returns), asked from the
 * facade at most every 30 seconds so that a metrics scrape does not become a store query. A failing store keeps the
 * last value: a gauge must not throw.
 */
internal class OrphanCount(private val facade: ObjectProvider<Travako>, private val clock: Clock) {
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
            value = travako.list(JobFilter(status = setOf(JobStatus.WAITING))).count { it.handler !in handlers }
        } catch (_: RuntimeException) {
            // keep the last value
        }
    }
}
