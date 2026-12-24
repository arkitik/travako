package io.arkitik.travako.store

import java.time.Instant

public data class RunnerInfo(
    val cluster: String,
    val runnerId: String,
    val host: String,
    val startedAt: Instant,
    val version: String,
)
