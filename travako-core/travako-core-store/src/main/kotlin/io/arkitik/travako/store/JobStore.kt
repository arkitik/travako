package io.arkitik.travako.store

import io.arkitik.travako.JobFilter

/** Job management, used by the facade. */
public interface JobStore {
    /** Never changes the state of a RUNNING job; with [OnConflict.KEEP] an existing row is returned untouched. */
    public fun upsertJob(job: NewJob): UpsertResult

    public fun deleteJob(cluster: String, key: String): Boolean

    public fun find(cluster: String, key: String): JobRecord?

    public fun list(cluster: String, filter: JobFilter): List<JobRecord>

    public fun setPaused(cluster: String, key: String, paused: Boolean): Boolean

    public fun triggerNow(cluster: String, key: String): Boolean
}
