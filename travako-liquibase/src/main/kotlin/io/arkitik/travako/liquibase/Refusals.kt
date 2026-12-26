package io.arkitik.travako.liquibase

/** The messages of the refusals that name what was found and what to set; no locale-dependent formatting. */
internal object Refusals {
    const val JOB_TABLE = "travako_job_instance"

    /** A v3 job table exists under another prefix; the run stops, with or without `travako.new-install`. */
    fun otherPrefix(wanted: String, found: List<String>): String {
        val prefixes = found.joinToString { "'${it.dropLast(JOB_TABLE.length)}'" }
        return "no v3 job table named $wanted exists, but the schema has ${found.joinToString()}; the run is " +
            "stopped so that it does not migrate nothing (also with travako.new-install=true). Set " +
            "travako.table-prefix to the prefix of the tables to migrate (the text before $JOB_TABLE: $prefixes). " +
            "Nothing was changed"
    }

    /** A zone or a prefix is set, no v3 table exists under any prefix, and it is not declared a new install. */
    fun noV3Table(jobs: String, params: String, prefix: String): String =
        "no v3 job table was found (looked for $jobs and $params) although travako.zone or travako.table-prefix " +
            "is set, so the run is stopped instead of migrating nothing; for a new install set " +
            "travako.new-install=true" + underscoreHint(prefix)

    private fun underscoreHint(prefix: String): String =
        if (prefix.isEmpty() || prefix.endsWith("_")) {
            ""
        } else {
            ". v3 puts an underscore after its prefix: the v3 setting '$prefix' gives tables named " +
                "'${prefix}_$JOB_TABLE', so set travako.table-prefix to '${prefix}_'"
        }
}
