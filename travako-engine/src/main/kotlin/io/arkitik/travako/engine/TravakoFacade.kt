package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobView
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.handler.CLASS_HANDLER_PREFIX
import io.arkitik.travako.engine.handler.HandlerRegistry
import io.arkitik.travako.engine.loop.PollWakeup

/** The [Travako] implementation: delegates to the admin and the runtime, and wakes the poller after changes. */
// Suppressed on purpose: this class implements the 15-operation facade fixed by contracts/protocol-api.md.
@Suppress("TooManyFunctions")
internal class TravakoFacade(
    private val admin: JobAdmin,
    private val handlers: HandlerRegistry,
    private val runtime: TravakoRuntime,
    private val wakeup: PollWakeup,
) : Travako {
    override fun schedule(spec: JobSpec): JobView = admin.schedule(spec).also { wakeup.wake() }

    override fun scheduleIfAbsent(spec: JobSpec): Boolean = admin.scheduleIfAbsent(spec).also { wakeup.wake() }

    override fun reschedule(key: String, schedule: Schedule): JobView? =
        admin.reschedule(key, schedule)?.also { wakeup.wake() }

    override fun updateParams(key: String, params: Map<String, String>): JobView? =
        admin.updateParams(key, params)?.also { wakeup.wake() }

    override fun pause(key: String): Boolean = admin.pause(key)

    override fun resume(key: String): Boolean = admin.resume(key).also { wakeup.wake() }

    override fun triggerNow(key: String): Boolean = admin.triggerNow(key).also { wakeup.wake() }

    override fun cancel(key: String): Boolean = admin.cancel(key)

    override fun get(key: String): JobView? = admin.get(key)

    override fun list(filter: JobFilter): List<JobView> = admin.list(filter)

    override fun registerHandler(name: String, job: Job) {
        handlers.register(name, job)
        wakeup.wake()
    }

    override fun registerHandler(jobClass: Class<out Job>, job: Job) =
        registerHandler(CLASS_HANDLER_PREFIX + jobClass.name, job)

    override fun unregisterHandler(name: String): Boolean = handlers.unregister(name)

    override fun handlers(): Set<String> = handlers.names()

    override fun start() = runtime.start()

    override fun close() = runtime.close()
}
