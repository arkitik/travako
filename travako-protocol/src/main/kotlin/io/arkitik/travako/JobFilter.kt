package io.arkitik.travako

import java.time.Instant

/**
 * Selects jobs to list. An empty filter lists all jobs of the cluster.
 * `limit` is positive, 1000 by default, and counts only jobs that pass every other criterion.
 */
data class JobFilter(
    val status: Set<JobStatus> = emptySet(),
    val handler: String? = null,
    val limit: Int = DEFAULT_LIMIT,
    /** Only jobs whose next fire is before this time. */
    val dueBefore: Instant? = null,
    /** Leaves out jobs with these handlers. */
    val excludeHandlers: Set<String> = emptySet(),
) {
    init {
        require(limit >= 1) { "limit must be at least 1 but was $limit" }
    }

    private companion object {
        const val DEFAULT_LIMIT = 1000
    }
}
