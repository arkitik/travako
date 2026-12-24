package io.arkitik.travako

/**
 * The facade of a running scheduler node (contracts/protocol-api.md). The implementation is built with
 * `TravakoEngine.builder()` in `travako-engine`; `close()` is a graceful shutdown.
 */
// Suppressed on purpose: the facade is one public surface of 15 operations fixed by contracts/protocol-api.md.
@Suppress("TooManyFunctions")
public interface Travako : AutoCloseable {
    /** Upsert by key; does not touch the state of a RUNNING job. */
    public fun schedule(spec: JobSpec): JobView

    /** True if the job was created, false if the key already existed. */
    public fun scheduleIfAbsent(spec: JobSpec): Boolean

    public fun reschedule(key: String, schedule: Schedule): JobView?

    public fun updateParams(key: String, params: Map<String, String>): JobView?

    public fun pause(key: String): Boolean

    public fun resume(key: String): Boolean

    /** True if the job was WAITING and is now due. */
    public fun triggerNow(key: String): Boolean

    /** Deletes the job. */
    public fun cancel(key: String): Boolean

    public fun get(key: String): JobView?

    public fun list(filter: JobFilter = JobFilter()): List<JobView>

    public fun registerHandler(name: String, job: Job)

    /** Registers the handler `class:<FQCN>`. */
    public fun registerHandler(jobClass: Class<out Job>, job: Job)

    /** Running jobs are not interrupted. */
    public fun unregisterHandler(name: String): Boolean

    public fun handlers(): Set<String>

    public fun start()

    /** Graceful shutdown. Redeclared so that Java callers do not have to handle `Exception` (it never throws one). */
    public override fun close()
}
