package io.arkitik.travako

/**
 * Selects jobs to list. An empty filter lists all jobs of the cluster.
 * `limit` follows data-model.md JobFilter.limit: positive, 1000 by default.
 */
public data class JobFilter(
    val status: Set<JobStatus> = emptySet(),
    val handler: String? = null,
    val limit: Int = DEFAULT_LIMIT,
) {
    init {
        require(limit >= 1) { "limit must be at least 1 but was $limit" }
    }

    private companion object {
        const val DEFAULT_LIMIT = 1000
    }
}
