package io.arkitik.travako.liquibase

import java.net.URLEncoder

private val NEEDS_ENCODING = Regex("[\\s=%]")

/**
 * What a run did (contracts/report-format.md): counts and one line per skipped job, per changed state and per
 * warning, sorted by cluster and key so that two runs print the same report.
 */
internal class MigrationReport {
    private class Line(val cluster: String, val key: String, val text: String)

    private var migrated = 0
    private var alreadyPresent = 0
    private val skips = mutableListOf<Line>()
    private val states = mutableListOf<Line>()
    private val notes = mutableListOf<Line>()
    private var interruption: String? = null

    fun migrated(count: Int) {
        migrated += count
    }

    fun skipped(cluster: String, key: String, reason: SkipReason, field: String?) {
        if (reason == SkipReason.ALREADY_PRESENT) alreadyPresent++
        val extra = field?.let { " field=${encode(it)}" }.orEmpty()
        skips += line(cluster, key, "SKIP", "reason=${encode(reason.text)}$extra")
    }

    fun stateChanged(cluster: String, key: String, change: StateChange) {
        states += line(cluster, key, "STATE", "from=${change.from} to=${change.to}")
    }

    fun warning(cluster: String, key: String, note: String) {
        notes += line(cluster, key, "WARN", "note=${encode(note)}")
    }

    /** Marks the report as covering only the batches committed before a failure (the run can be repeated). */
    fun interrupted(reason: String) {
        interruption = reason
    }

    val skippedCount: Int get() = skips.size
    val migratedCount: Int get() = migrated

    /** The summary line: `found = migrated + skipped`. */
    fun summary(): String =
        "found=${migrated + skips.size} migrated=$migrated skipped=${skips.size} state-changed=${states.size} " +
            "already-present=$alreadyPresent"

    /** The detail lines: PARTIAL (only after a failure), then SKIP, STATE, WARN, each sorted by cluster and key. */
    fun details(): List<String> = listOfNotNull(interruption?.let { "PARTIAL reason=${encode(it)}" }) +
        listOf(skips, states, notes).flatMap { lines ->
            lines.sortedWith(compareBy({ it.cluster }, { it.key })).map { it.text }
        }

    /** The whole file or log text. */
    fun render(): List<String> = listOf("travako-migration-report 1", summary()) + details()

    private fun line(cluster: String, key: String, tag: String, rest: String) =
        Line(cluster, key, "$tag cluster=${encode(cluster)} key=${encode(key)} $rest")

    private fun encode(value: String): String {
        if (!NEEDS_ENCODING.containsMatchIn(value)) return value
        return URLEncoder.encode(value, Charsets.UTF_8).replace("+", "%20")
    }
}
