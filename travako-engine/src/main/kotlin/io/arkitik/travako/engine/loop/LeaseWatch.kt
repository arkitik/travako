package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.event.ListenerDispatcher
import org.slf4j.LoggerFactory
import java.time.Duration

private const val TICKS_PER_HEARTBEAT = 10L

/**
 * Cancels runs when no heartbeat has succeeded for a lease less half a heartbeat, because another node may then take
 * them. It never calls the store and has its own thread, so an unreachable or hung database cannot stop it. Elapsed
 * time is measured with this node's monotonic clock; no instant is compared between nodes.
 */
internal class LeaseWatch(
    private val running: RunningSource,
    private val events: ListenerDispatcher,
    private val settings: HeartbeatSettings,
    private val nanos: () -> Long = System::nanoTime,
) : Loop {
    private val log = LoggerFactory.getLogger(LeaseWatch::class.java)
    private val limit = settings.lease.minus(settings.interval.dividedBy(2)).toNanos()

    @Volatile
    private var renewedAt = nanos()

    /** Call before a heartbeat is sent; run the result once the store has extended the leases. */
    fun beatSent(): Runnable {
        val sentAt = nanos()
        return Runnable { renewedAt = sentAt }
    }

    override fun tick(): Duration {
        val now = nanos()
        // All runs are cancelled before any is reported: a listener that blocks must not delay a cancel.
        running.current()
            .filter { minOf(now - renewedAt, now - it.leasedAt) >= limit && it.loseLease() }
            .forEach(::report)
        return settings.interval.dividedBy(TICKS_PER_HEARTBEAT)
    }

    private fun report(work: RunningWork) {
        log.warn("No successful heartbeat within the lease; job {} is cancelled, it may run elsewhere", work.jobKey)
        events.onLeaseLost(work)
    }
}
