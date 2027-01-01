package io.arkitik.travako.store

import io.arkitik.travako.JobFilter
import io.arkitik.travako.Schedule
import java.time.Instant

/** Job management, used by the facade. */
interface JobStore {
    /** Never changes the state of a RUNNING job; with [OnConflict.KEEP] an existing row is returned untouched. */
    fun upsertJob(job: NewJob): UpsertResult

    /**
     * Changes the schedule of an existing job and nothing else in its spec; false when there is no such job. The state
     * follows as for [upsertJob] with [OnConflict.UPDATE]: a job that is not running is due at [nextFireAt], a running
     * one takes it as its next fire if the schedule differs. It never creates a job.
     */
    fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean

    /** Replaces the params of an existing job and nothing else; false when there is no such job. Never creates one. */
    fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean

    fun deleteJob(cluster: String, key: String): Boolean

    fun find(cluster: String, key: String): JobRecord?

    fun list(cluster: String, filter: JobFilter): List<JobRecord>

    fun setPaused(cluster: String, key: String, paused: Boolean): Boolean

    fun triggerNow(cluster: String, key: String): Boolean
}
