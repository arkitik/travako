package io.arkitik.travako.store

import java.time.Instant

/** Recovery and cleanup. Every method is idempotent and safe to run on every node at once. */
interface MaintenanceStore {
    /** RUNNING jobs whose lease expired go back to WAITING, or to PAUSED if a pause was requested; returns how many. */
    fun reclaimExpired(cluster: String): Int

    /**
     * Deletes DONE and FAILED jobs last changed before [doneBefore], except those in [keepJobs], and DOWN runners last
     * seen before [runnersBefore].
     */
    fun purge(
        cluster: String,
        doneBefore: Instant,
        runnersBefore: Instant,
        keepJobs: Set<String> = emptySet(),
    ): PurgeResult
}
