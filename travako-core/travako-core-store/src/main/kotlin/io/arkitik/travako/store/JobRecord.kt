package io.arkitik.travako.store

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import java.time.Instant

/** The stored form of a job: the [JobSpec] fields plus the bookkeeping of data-model.md JobRecord. */
public data class JobRecord(
    val cluster: String,
    val spec: JobSpec,
    val status: JobStatus,
    val pauseRequested: Boolean,
    val nextFireAt: Instant?,
    val lastFireAt: Instant?,
    val owner: String?,
    val leaseUntil: Instant?,
    val version: Long,
    val attempt: Int,
    val lastError: String?,
    val createdAt: Instant,
    val updatedAt: Instant,
)
