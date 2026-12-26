package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobView
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako

/**
 * The facade of the engine this starter builds. An engine's `close` is permanent, but Spring can stop a context and
 * start it again (`stop()` then `start()`, a CRaC restore): the lifecycle then calls [reopen], which builds a fresh
 * engine over the same store, and registers the job beans in it again. A `start` on the facade alone after a close
 * still fails, as an engine's does. Jobs live in the store, so they are kept; handlers a
 * caller registered by hand on the facade are not (register them after the restart, e.g. in a `SmartLifecycle`).
 */
// Suppressed on purpose: the class forwards the 15 operations of the facade, which is fixed by the protocol contract.
@Suppress("TooManyFunctions")
internal class RestartableTravako(private val build: () -> Travako) : Travako {
    @Volatile private var current: Travako = build()
    private var closed = false

    /** After a close, builds the fresh engine that the next [start] starts; does nothing when the engine is open. */
    @Synchronized
    fun reopen() {
        if (!closed) return
        current = build()
        closed = false
    }

    override fun start() = current.start()

    @Synchronized
    override fun close() {
        closed = true
        current.close()
    }

    override fun schedule(spec: JobSpec): JobView = current.schedule(spec)

    override fun scheduleIfAbsent(spec: JobSpec): Boolean = current.scheduleIfAbsent(spec)

    override fun reschedule(key: String, schedule: Schedule): JobView? = current.reschedule(key, schedule)

    override fun updateParams(key: String, params: Map<String, String>): JobView? = current.updateParams(key, params)

    override fun pause(key: String): Boolean = current.pause(key)

    override fun resume(key: String): Boolean = current.resume(key)

    override fun triggerNow(key: String): Boolean = current.triggerNow(key)

    override fun cancel(key: String): Boolean = current.cancel(key)

    override fun get(key: String): JobView? = current.get(key)

    override fun list(filter: JobFilter): List<JobView> = current.list(filter)

    override fun registerHandler(name: String, job: Job) = current.registerHandler(name, job)

    override fun registerHandler(jobClass: Class<out Job>, job: Job) = current.registerHandler(jobClass, job)

    override fun unregisterHandler(name: String): Boolean = current.unregisterHandler(name)

    override fun handlers(): Set<String> = current.handlers()
}
