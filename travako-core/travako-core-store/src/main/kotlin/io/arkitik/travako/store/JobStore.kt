package io.arkitik.travako.store

import io.arkitik.travako.JobFilter

/** Job management, used by the facade. */
interface JobStore {
    /** Never changes the state of a RUNNING job; with [OnConflict.KEEP] an existing row is returned untouched. */
    fun upsertJob(job: NewJob): UpsertResult

    fun deleteJob(cluster: String, key: String): Boolean

    fun find(cluster: String, key: String): JobRecord?

    fun list(cluster: String, filter: JobFilter): List<JobRecord>

    fun setPaused(cluster: String, key: String, paused: Boolean): Boolean

    fun triggerNow(cluster: String, key: String): Boolean
}
