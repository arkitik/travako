package io.arkitik.travako.engine.handler

import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap

/** Handlers this node recently failed to resolve, excluded from claiming until their entry expires. */
internal class MissingHandlerCache(private val clock: Clock, private val ttl: Duration) {
    private val expiry = ConcurrentHashMap<String, Instant>()

    fun markMissing(handler: String) {
        expiry[handler] = clock.instant().plus(ttl)
    }

    /** Forgets [handler], e.g. because it was registered. */
    fun clear(handler: String) {
        expiry.remove(handler)
    }

    fun excluded(): Set<String> {
        val now = clock.instant()
        expiry.values.removeIf { !it.isAfter(now) }
        // Not `toSet()`: it reads the size first, so a clear in between makes it throw.
        return LinkedHashSet(expiry.keys)
    }
}
