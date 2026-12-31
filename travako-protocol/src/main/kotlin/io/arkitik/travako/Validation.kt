package io.arkitik.travako

import java.time.Duration

private const val MAX_TEXT_LENGTH = 190
private const val NANOS_PER_MILLI = 1_000_000

internal fun invalid(field: String, reason: String): Nothing = throw InvalidJobSpec("$field $reason")

internal fun requireName(field: String, value: String) {
    if (value.isBlank()) invalid(field, "must not be blank")
    if (value.length > MAX_TEXT_LENGTH) {
        invalid(field, "must be at most $MAX_TEXT_LENGTH characters but has ${value.length}")
    }
}

internal fun requirePositive(field: String, value: Duration) {
    if (value.isZero || value.isNegative) invalid(field, "must be positive but was $value")
}

/** For durations that are stored as a number of milliseconds: anything finer would be lost. */
internal fun requireWholeMillis(field: String, value: Duration) {
    if (value.nano % NANOS_PER_MILLI != 0) invalid(field, "must be a whole number of milliseconds but was $value")
}

internal fun requireNotNegative(field: String, value: Duration) {
    if (value.isNegative) invalid(field, "must not be negative but was $value")
}
