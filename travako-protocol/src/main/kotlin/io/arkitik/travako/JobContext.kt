package io.arkitik.travako

import java.time.Instant

/** What a running job can see about the run it is part of. */
public interface JobContext {
    public val jobKey: String
    public val handler: String
    public val params: Map<String, String>

    /** The fire time this run is for (not "now"). */
    public val scheduledAt: Instant

    /** 1 for the first try. */
    public val attempt: Int
    public val runnerId: String

    /** Grows with every claim of this job; pass it to downstream writes. */
    public val fence: Long

    /** `<cluster>/<jobKey>/<scheduledAt>`, stable across retries and reclaims. */
    public val idempotencyKey: String

    /** True after shutdown or timeout; stop at the next safe point. */
    public val isCancelled: Boolean
}
