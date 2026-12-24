package io.arkitik.travako.store

import java.time.Instant

/** Recovery and cleanup. Every method is idempotent and safe to run on every node at once. */
public interface MaintenanceStore {
    /** RUNNING jobs whose lease expired go back to WAITING; returns how many. */
    public fun reclaimExpired(cluster: String): Int

    public fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant): PurgeResult
}
