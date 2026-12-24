package io.arkitik.travako.store

import java.time.Duration
import java.time.Instant

private const val DEFAULT_ALIVE_SECONDS = 30L

/**
 * A runner's identity. `aliveWithin` is how recent a heartbeat must be for the runner to count as live: a different
 * host registering the same id while the old one is live is refused ([io.arkitik.travako.DuplicateRunnerId]).
 */
public data class RunnerInfo(
    val cluster: String,
    val runnerId: String,
    val host: String,
    val startedAt: Instant,
    val version: String,
    val aliveWithin: Duration = Duration.ofSeconds(DEFAULT_ALIVE_SECONDS),
)
