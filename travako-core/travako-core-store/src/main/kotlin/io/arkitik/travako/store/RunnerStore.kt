package io.arkitik.travako.store

import java.time.Instant

interface RunnerStore {
    /**
     * Upsert; if the store has a row for this id, also releases the jobs its previous process left RUNNING. Without a
     * row it releases nothing: a running node whose row was removed registers again, and its jobs still run. Throws
     * [io.arkitik.travako.DuplicateRunnerId] if another host holds the id and its heartbeat is recent.
     */
    fun registerRunner(runner: RunnerInfo)

    /** Extends the leases of the runner's RUNNING jobs; false, and nothing extended, if the runner row is gone. */
    fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): Boolean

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
