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

    fun reschedule(key: String, schedule: Schedule): JobView? = jobs.find(cluster, key)?.let {
        writer.upsert(it.spec.copy(schedule = schedule), OnConflict.UPDATE).job.toView()
    }

    fun updateParams(key: String, params: Map<String, String>): JobView? = jobs.find(cluster, key)?.let {
        writer.upsert(it.spec.copy(params = params), OnConflict.UPDATE, it.nextFireAt).job.toView()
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
    private val calculator: NextFireCalculator,
) {
    fun upsert(spec: JobSpec, onConflict: OnConflict, at: Instant? = null): UpsertResult =
        jobs.upsertJob(NewJob(cluster, spec, at ?: firstFire(spec), onConflict))

    private fun firstFire(spec: JobSpec): Instant =
        calculator.first(spec.schedule, clock.now()) ?: throw InvalidJobSpec("schedule never fires: ${spec.schedule}")
}

internal fun JobRecord.toView(): JobView = JobView(
    key = spec.key, handler = spec.handler, schedule = spec.schedule, params = spec.params, status = status,
    nextFireAt = nextFireAt, lastFireAt = lastFireAt, owner = owner, attempt = attempt,
)
