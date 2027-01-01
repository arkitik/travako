package io.arkitik.travako.engine

import io.arkitik.travako.InvalidJobSpec
import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobView
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.schedule.NextFireCalculator
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.OnConflict
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.UpsertResult
import java.time.Instant

/** Job management for the facade: turns specs into store rows (one atomic call each) and rows into views. */
internal class JobAdmin(
    private val cluster: String,
    private val jobs: JobStore,
    private val writer: SpecWriter,
) {
    fun schedule(spec: JobSpec): JobView = writer.upsert(spec, OnConflict.UPDATE).job.toView()

    fun scheduleIfAbsent(spec: JobSpec): Boolean = writer.upsert(spec, OnConflict.KEEP).created

    // The job is read only to know that it exists and to validate the change; what was read is never written back.
    fun reschedule(key: String, schedule: Schedule): JobView? {
        jobs.find(cluster, key) ?: return null
        return if (jobs.updateSchedule(cluster, key, schedule, writer.firstFire(schedule))) get(key) else null
    }

    fun updateParams(key: String, params: Map<String, String>): JobView? {
        val changed = jobs.find(cluster, key)?.spec?.copy(params = params) ?: return null
        return if (jobs.updateParams(cluster, key, changed.params)) get(key) else null
    }

    fun pause(key: String): Boolean = jobs.setPaused(cluster, key, true)

    fun resume(key: String): Boolean = jobs.setPaused(cluster, key, false)

    fun triggerNow(key: String): Boolean = jobs.triggerNow(cluster, key)

    fun cancel(key: String): Boolean = jobs.deleteJob(cluster, key)

    fun get(key: String): JobView? = jobs.find(cluster, key)?.toView()

    fun list(filter: JobFilter): List<JobView> = jobs.list(cluster, filter).map { it.toView() }
}

/** Writes a spec as a row: computes the first fire from the store's clock. */
internal class SpecWriter(
    private val cluster: String,
    private val jobs: JobStore,
    private val clock: StoreClock,
) {
    fun upsert(spec: JobSpec, onConflict: OnConflict, at: Instant? = null, keepParams: Boolean = false): UpsertResult =
        jobs.upsertJob(NewJob(cluster, spec, at ?: firstFire(spec.schedule), onConflict, keepParams))

    /**
     * Changes the spec of an existing job and nothing else: its state and fire time stay (OnConflict.UPDATE_SPEC).
     * A job deleted meanwhile stays deleted: the store does nothing for an unknown key.
     */
    fun updateSpec(spec: JobSpec, keepParams: Boolean = false) {
        jobs.upsertJob(NewJob(cluster, spec, clock.now(), OnConflict.UPDATE_SPEC, keepParams))
    }

    /**
     * Applies a code-declared spec at start (design 8): a new job is created; an existing one takes the declared
     * schedule, handler and policies. Its runtime state stays: a finished job stays finished, the next fire of an
     * unchanged schedule is not moved, a paused job stays paused, and params set through the API are kept when the
     * declaration has none: they are then not written at all, so a change made through the API while this runs
     * survives. Only a changed schedule gets a new first fire.
     */
    fun declare(spec: JobSpec) {
        val keep = spec.params.isEmpty()
        val existing = jobs.find(cluster, spec.key)
        if (existing == null) {
            upsert(spec, OnConflict.UPDATE, keepParams = keep)
            return
        }
        val declared = if (keep) spec.copy(params = existing.spec.params) else spec
        when {
            declared.schedule != existing.spec.schedule -> upsert(declared, OnConflict.UPDATE, keepParams = keep)
            declared != existing.spec -> updateSpec(declared, keep)
        }
    }

    fun firstFire(schedule: Schedule): Instant =
        NextFireCalculator.first(schedule, clock.now()) ?: throw InvalidJobSpec("schedule never fires: $schedule")
}

internal fun JobRecord.toView(): JobView = JobView(
    key = spec.key, handler = spec.handler, schedule = spec.schedule, params = spec.params, status = status,
    nextFireAt = nextFireAt, lastFireAt = lastFireAt, owner = owner, attempt = attempt,
    lastError = lastError, leaseUntil = leaseUntil,
)
