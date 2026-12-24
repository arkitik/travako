package io.arkitik.travako.store.tck

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.TravakoStore
import java.time.Duration
import java.time.Instant

internal const val CLUSTER = "c"
internal val LEASE: Duration = Duration.ofSeconds(30)
internal val EVERY_MINUTE: Schedule = Schedule.every(Duration.ofMinutes(1))

/** A request for runner `r1` that can run handler `h` in cluster `c`; tests adapt it with `copy`. */
internal val BASE_REQUEST = ClaimRequest(CLUSTER, "r1", setOf("h"), emptySet(), emptySet(), 10, LEASE)

internal fun spec(key: String, handler: String = "h"): JobSpec = JobSpec(key, handler, EVERY_MINUTE)

/** Creates a job due at [at] and returns the stored row. */
internal fun TravakoStore.add(key: String, at: Instant, handler: String = "h", cluster: String = CLUSTER): JobRecord =
    upsertJob(NewJob(cluster, spec(key, handler), at)).job

internal fun TravakoStore.row(key: String): JobRecord = checkNotNull(find(CLUSTER, key)) { "no job $key" }
