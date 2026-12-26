package io.arkitik.travako.liquibase

/** Why a job is not migrated; [text] is the word of the report (contracts/report-format.md). */
internal enum class SkipReason(val text: String) {
    ALREADY_PRESENT("already present"),
    UNKNOWN_STATUS("unknown status"),
    UNKNOWN_TRIGGER("unknown trigger type"),
    BAD_INTERVAL("bad interval"),
    CLUSTER_TOO_LONG("cluster too long"),
    KEY_TOO_LONG("key too long"),
    HANDLER_TOO_LONG("handler too long"),
    PARAMS_TOO_LARGE("params too large"),
}

/** Thrown inside the converters to skip one job; caught by `JobConverter` and turned into a report line. */
internal class SkipJob(val reason: SkipReason, val field: String? = null) : RuntimeException(reason.text)
