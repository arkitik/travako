package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job
import java.util.concurrent.ConcurrentHashMap

/** The handlers this node can run, changeable while running; read at every poll. */
internal class HandlerRegistry {
    private val handlers = ConcurrentHashMap<String, Job>()

    fun register(name: String, job: Job) {
        require(name.isNotBlank()) { "handler name must not be blank" }
        handlers[name] = job
    }

    /** Returns whether the handler existed. Running jobs are not interrupted. */
    fun unregister(name: String): Boolean = handlers.remove(name) != null

    fun find(name: String): Job? = handlers[name]

    // Not `toSet()`: it reads the size first, so an unregister in between makes it throw.
    fun names(): Set<String> = LinkedHashSet(handlers.keys)
}
