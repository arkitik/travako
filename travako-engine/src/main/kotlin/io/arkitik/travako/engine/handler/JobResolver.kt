package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job

internal const val CLASS_HANDLER_PREFIX = "class:"

/** Finds the job for a handler name: the registry first, then the factory for `class:` names. */
internal class JobResolver(
    private val registry: HandlerRegistry,
    private val factory: JobFactory?,
    private val missing: MissingHandlerCache,
) {
    fun resolve(handler: String): Job? =
        registry.find(handler) ?: classHandler(handler)

    /** Prefixes the node claims lazily; empty when there is no factory. */
    fun prefixes(): Set<String> = if (factory == null) emptySet() else setOf(CLASS_HANDLER_PREFIX)

    /** Handlers not to claim for now; a handler registered since it went missing is no longer one of them. */
    fun excluded(): Set<String> = missing.excluded().filter { name ->
        (registry.find(name) == null).also { absent -> if (!absent) missing.clear(name) }
    }.toSet()

    fun markMissing(handler: String) = missing.markMissing(handler)

    private fun classHandler(handler: String): Job? =
        if (factory != null && handler.startsWith(CLASS_HANDLER_PREFIX)) {
            factory.create(handler.removePrefix(CLASS_HANDLER_PREFIX))
        } else {
            null
        }
}
