package io.arkitik.travako.engine.schedule

import java.util.BitSet

/** The set of values one cron field accepts. */
internal class CronField(private val allowed: BitSet) {
    /** How many values it accepts. */
    val size: Int get() = allowed.cardinality()

    fun matches(value: Int): Boolean = allowed.get(value)
}
