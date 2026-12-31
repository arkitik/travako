package io.arkitik.travako

/**
 * The facade of a running scheduler node (contracts/protocol-api.md). The implementation is built with
 * `TravakoEngine.builder()` in `travako-engine`; `close()` is a graceful shutdown.
 */
// Suppressed on purpose: the facade is one public surface of 15 operations fixed by contracts/protocol-api.md.
@Suppress("TooManyFunctions")
interface Travako : AutoCloseable {
    /** Upsert by key; does not touch the state of a RUNNING job. */
    fun schedule(spec: JobSpec): JobView

    /** True if the job was created, false if the key already existed. */
    fun scheduleIfAbsent(spec: JobSpec): Boolean

    fun reschedule(key: String, schedule: Schedule): JobView?

    fun updateParams(key: String, params: Map<String, String>): JobView?

    fun pause(key: String): Boolean

    fun resume(key: String): Boolean

    /** True if the job was WAITING and is now due. */
    fun triggerNow(key: String): Boolean

    /** Deletes the job. */
    fun cancel(key: String): Boolean

    fun get(key: String): JobView?

    fun list(filter: JobFilter = JobFilter()): List<JobView>

    fun registerHandler(name: String, job: Job)

    /** Registers the handler `class:<FQCN>`. */
    fun registerHandler(jobClass: Class<out Job>, job: Job)

    /** Running jobs are not interrupted. */
    fun unregisterHandler(name: String): Boolean

    fun handlers(): Set<String>

    fun start()

    /** Graceful shutdown. Redeclared so that Java callers do not have to handle `Exception` (it never throws one). */
    override fun close()
}
