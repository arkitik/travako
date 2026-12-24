package io.arkitik.travako.store

import io.arkitik.travako.JobSpec
import java.time.Instant

/**
 * What [JobStore.upsertJob] does when `(cluster, key)` already exists.
 * `UPDATE` replaces the spec and, for a job that is not running, takes the new fire time.
 * `KEEP` returns the row untouched.
 * `UPDATE_SPEC` replaces the spec and nothing else: status, fire time, attempt and bookkeeping stay as they are.
 * For a key that does not exist it does nothing (it never creates a job, so a job deleted meanwhile is not brought
 * back); the result then has `created = false` and a record that was not stored.
 */
public enum class OnConflict { UPDATE, KEEP, UPDATE_SPEC }

/** A job to create or update, with its first fire time already computed by the engine. */
public data class NewJob(
    val cluster: String,
    val spec: JobSpec,
    val nextFireAt: Instant,
    val onConflict: OnConflict = OnConflict.UPDATE,
)
