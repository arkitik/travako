package io.arkitik.travako.store

import java.time.Instant

public interface RunnerStore {
    /**
     * Upsert; also releases jobs a previous process with this id left RUNNING. Throws
     * [io.arkitik.travako.DuplicateRunnerId] if another host holds the id and its heartbeat is recent.
     */
    public fun registerRunner(runner: RunnerInfo)

    /** Extends the leases of the runner's RUNNING jobs; reports `runnerKnown=false` if the runner row is gone. */
    public fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult

    /** Marks the runner DOWN and releases its RUNNING jobs; returns the number of jobs released. */
    public fun deregisterRunner(cluster: String, runnerId: String): Int
}
