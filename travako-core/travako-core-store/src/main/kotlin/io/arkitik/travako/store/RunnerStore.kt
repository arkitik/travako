package io.arkitik.travako.store

import java.time.Instant

interface RunnerStore {
    /**
     * Upsert; also releases jobs a previous process with this id left RUNNING. Throws
     * [io.arkitik.travako.DuplicateRunnerId] if another host holds the id and its heartbeat is recent.
     */
    fun registerRunner(runner: RunnerInfo)

    /** Extends the leases of the runner's RUNNING jobs; reports `runnerKnown=false` if the runner row is gone. */
    fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): HeartbeatResult

    /**
     * The RUNNING jobs held by the runner, in one read. It does not read the job spec or params, so a damaged row
     * does not make it fail.
     */
    fun runningOf(cluster: String, runnerId: String): List<RunningRow>

    /**
     * Marks the runner DOWN and releases its RUNNING jobs: PAUSED if a pause was requested, else WAITING. Returns the
     * number of jobs released.
     */
    fun deregisterRunner(cluster: String, runnerId: String): Int
}
