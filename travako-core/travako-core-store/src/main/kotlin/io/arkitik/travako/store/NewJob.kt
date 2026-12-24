package io.arkitik.travako.store

import io.arkitik.travako.JobSpec
import java.time.Instant

/** What [JobStore.upsertJob] does when `(cluster, key)` already exists. */
public enum class OnConflict { UPDATE, KEEP }

/** A job to create or update, with its first fire time already computed by the engine. */
public data class NewJob(
    val cluster: String,
    val spec: JobSpec,
    val nextFireAt: Instant,
    val onConflict: OnConflict = OnConflict.UPDATE,
)
