package io.arkitik.travako.store

import java.time.Instant

/** Temporary ownership of a job; `fence` equals the job's version after the claim. */
public data class Claim(val job: JobRecord, val scheduledAt: Instant, val fence: Long)
