package io.arkitik.travako.bench

import java.util.Locale

private const val PERCENT = 100

/** The markdown table that the README says to paste into docs/benchmark-report.md. */
public fun table(rows: List<Row>): String = buildString {
    appendLine("| Measure | Measured | Design target (section 13) | Result |")
    appendLine("|---------|----------|----------------------------|--------|")
    rows.forEach { appendLine(it.line()) }
}

/** The p-th percentile (0..100) of [values], nearest rank. */
public fun percentile(values: List<Long>, p: Int): Long {
    val sorted = values.sorted()
    val rank = (p * sorted.size + PERCENT - 1) / PERCENT
    return sorted[(rank - 1).coerceIn(0, sorted.size - 1)]
}

/** One decimal, with a point whatever the locale of the machine. */
public fun one(value: Double): String = String.format(Locale.ROOT, "%.1f", value)
