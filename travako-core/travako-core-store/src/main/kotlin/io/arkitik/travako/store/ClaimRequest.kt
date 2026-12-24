package io.arkitik.travako.store

import java.time.Duration

public data class ClaimRequest(
    val cluster: String,
    val runnerId: String,
    /** Exact handler names this node can run. */
    val handlers: Set<String>,
    /** For example `class:`, resolved lazily by the job factory; empty if there is no factory. */
    val handlerPrefixes: Set<String>,
    /** Handlers this node recently failed to resolve. */
    val excludeHandlers: Set<String>,
    val limit: Int,
    val leaseDuration: Duration,
)
