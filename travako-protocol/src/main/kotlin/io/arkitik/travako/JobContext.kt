package io.arkitik.travako

import java.time.Instant

/** What a running job can see about the run it is part of. */
interface JobContext {
    val jobKey: String
    val handler: String
    val params: Map<String, String>

    /** The fire time this run is for (not "now"). */
    val scheduledAt: Instant

    /** 1 for the first try. */
    val attempt: Int
    val runnerId: String

    /** Grows with every claim of this job; pass it to downstream writes. */
    val fence: Long

    /** `<cluster>/<jobKey>/<scheduledAt>`, stable across retries and reclaims. */
    val idempotencyKey: String

    /**
     * True once the engine wants this run to stop: shutdown, timeout, or a lease that is lost or can no longer be
     * renewed. Stop at the next safe point. After shutdown or a lost lease, a run that saw `true` is handed back and
     * runs again; a run that returns or throws without having seen it counts as succeeded or failed. Shutdown always
     * hands the run back. A timeout counts as a failure. A lost lease does not interrupt the thread.
     */
    val isCancelled: Boolean
}
