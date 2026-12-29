package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.StoreClock
import java.time.Duration

/** What a node can claim right now. */
internal data class HandlerSet(val names: Set<String>, val prefixes: Set<String>, val excluded: Set<String>)

internal fun interface HandlerSource {
    fun current(): HandlerSet
}

internal fun interface Capacity {
    fun free(): Int
}

internal fun interface ClaimSink {
    /** [sentAt] is the `System.nanoTime` from before the claims were requested. */
    fun accept(claims: List<Claim>, sentAt: Long)
}

internal data class PollSettings(
    val cluster: String,
    val runnerId: String,
    val lease: Duration,
    val batchSize: Int,
    val minInterval: Duration,
    val maxInterval: Duration,
)

internal data class PollPorts(
    val handlers: HandlerSource,
    val capacity: Capacity,
    val sink: ClaimSink,
    val events: ListenerDispatcher,
)

private const val MAX_BACKOFF_DOUBLINGS = 20

/**
 * The poller (design 7.1): claims due jobs for the free worker slots and sleeps until the next due time. It makes
 * no store call when no worker is free, and backs off exponentially while the store fails.
 */
internal class PollLoop(
    private val claims: ClaimStore,
    private val clock: StoreClock,
    private val settings: PollSettings,
    private val ports: PollPorts,
) : Loop {
    private var failures = 0

    override fun tick(): Duration {
        val free = ports.capacity.free()
        if (free < 1) return settings.maxInterval
        return pollOnce(free)
    }

    // Suppressed on purpose: any store failure must lead to a backed-off retry, never to a dead poller.
    @Suppress("TooGenericExceptionCaught")
    private fun pollOnce(free: Int): Duration {
        val limit = minOf(free, settings.batchSize)
        return try {
            val sentAt = System.nanoTime()
            val result = claims.claimDue(request(limit))
            failures = 0
            ports.sink.accept(result.claims, sentAt)
            nextDelay(result, limit)
        } catch (e: Exception) {
            failures++
            ports.events.onStoreError("claimDue", e)
            backoff()
        }
    }

    private fun request(limit: Int): ClaimRequest {
        val handlers = ports.handlers.current()
        return ClaimRequest(
            cluster = settings.cluster, runnerId = settings.runnerId, handlers = handlers.names,
            handlerPrefixes = handlers.prefixes, excludeHandlers = handlers.excluded,
            limit = limit, leaseDuration = settings.lease,
        )
    }

    private fun nextDelay(result: ClaimResult, limit: Int): Duration {
        if (result.claims.size >= limit) return settings.minInterval
        val wake = result.nextWakeAt ?: return settings.maxInterval
        return Duration.between(clock.now(), wake).coerceIn(settings.minInterval, settings.maxInterval)
    }

    private fun backoff(): Duration {
        val doublings = minOf(failures, MAX_BACKOFF_DOUBLINGS)
        return settings.minInterval.multipliedBy(1L shl doublings).coerceAtMost(settings.maxInterval)
    }
}
