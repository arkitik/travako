package io.arkitik.travako

import java.time.Instant

/** Read model of a job: the public projection of a stored job. */
public data class JobView(
    val key: String,
    val handler: String,
    val schedule: Schedule,
    val params: Map<String, String>,
    val status: JobStatus,
    val nextFireAt: Instant?,
    val lastFireAt: Instant?,
    val owner: String?,
    val attempt: Int,
)
