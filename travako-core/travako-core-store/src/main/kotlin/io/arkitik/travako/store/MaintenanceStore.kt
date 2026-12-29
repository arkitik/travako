package io.arkitik.travako.store

import java.time.Instant

/** Recovery and cleanup. Every method is idempotent and safe to run on every node at once. */
public interface MaintenanceStore {
    /** RUNNING jobs whose lease expired go back to WAITING; returns how many. */
    public fun reclaimExpired(cluster: String): Int

    /**
     * Deletes DONE and FAILED jobs last changed before [doneBefore], except those in [keepJobs], and DOWN runners last
     * seen before [runnersBefore].
     */
    public fun purge(
        cluster: String,
        doneBefore: Instant,
        runnersBefore: Instant,
        keepJobs: Set<String> = emptySet(),
    ): PurgeResult
}
