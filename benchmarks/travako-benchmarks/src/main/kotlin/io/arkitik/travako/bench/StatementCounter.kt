package io.arkitik.travako.bench

import java.util.concurrent.atomic.AtomicLong

private val WRITES = Regex("^\\s*(UPDATE|INSERT|DELETE|MERGE)\\b", RegexOption.IGNORE_CASE)

/** Counts the statements that are executed through the data sources it wraps, and how many of them write. */
public class StatementCounter {
    private val all = AtomicLong()
    private val writes = AtomicLong()
    private val noRow = AtomicLong()

    public fun count(): Long = all.get()

    /** The UPDATE, INSERT, DELETE and MERGE statements among [count]. */
    public fun writeCount(): Long = writes.get()

    /** The updates that changed no row: the claim attempts a node lost to another node, among others. */
    public fun noRowCount(): Long = noRow.get()

    internal fun addNoRow() {
        noRow.incrementAndGet()
    }

    internal fun add(sql: String?) {
        all.incrementAndGet()
        if (sql != null && WRITES.containsMatchIn(sql)) writes.incrementAndGet()
    }
}
