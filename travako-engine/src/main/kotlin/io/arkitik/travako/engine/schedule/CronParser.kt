package io.arkitik.travako.engine.schedule

import java.util.BitSet

private const val MAX_SECOND_OR_MINUTE = 59
private const val MAX_HOUR = 23
private const val MAX_DAY = 31
private const val MAX_MONTH = 12
private const val SUNDAY_AS_SEVEN = 7

private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
private val WEEKDAYS = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

/** A field's name, legal values, and names that map to consecutive values from the range start. */
private class FieldSpec(val name: String, val range: IntRange, val names: List<String> = emptyList())

private val SPECS = listOf(
    FieldSpec("second", 0..MAX_SECOND_OR_MINUTE),
    FieldSpec("minute", 0..MAX_SECOND_OR_MINUTE),
    FieldSpec("hour", 0..MAX_HOUR),
    FieldSpec("day", 1..MAX_DAY),
    FieldSpec("month", 1..MAX_MONTH, MONTHS),
    FieldSpec("weekday", 0..SUNDAY_AS_SEVEN, WEEKDAYS),
)

private val WHITESPACE = Regex("\\s+")

/**
 * Parses the six-field cron format: numbers, ranges, lists, steps, month and weekday names, `*` and `?`. The protocol's
 * `CronSyntax` has already checked the expression; `CronParserTest` fails if the two stop agreeing.
 */
internal object CronParser {
    fun parse(expression: String): CronExpression {
        val parts = expression.trim().split(WHITESPACE)
        require(parts.size == SPECS.size) { "cron expression must have 6 fields: '$expression'" }
        return CronExpression(SPECS.zip(parts).map { (spec, text) -> parseField(spec, text) })
    }

    private fun parseField(spec: FieldSpec, text: String): CronField {
        val bits = BitSet()
        text.split(',').forEach { addItem(spec, it, bits) }
        if (spec.name == "weekday" && bits.get(SUNDAY_AS_SEVEN)) bits.set(0)
        return CronField(bits)
    }

    private fun addItem(spec: FieldSpec, item: String, bits: BitSet) {
        val pieces = item.split('/')
        val step = pieces.getOrNull(1)?.toInt() ?: 1
        val bounds = bounds(spec, pieces[0], pieces.size > 1)
        for (value in bounds.first..bounds.last step step) bits.set(value)
    }

    private fun bounds(spec: FieldSpec, base: String, hasStep: Boolean): IntRange = when {
        base == "*" || base == "?" -> spec.range
        '-' in base -> value(spec, base.substringBefore('-'))..value(spec, base.substringAfter('-'))
        hasStep -> value(spec, base)..spec.range.last
        else -> value(spec, base).let { it..it }
    }

    private fun value(spec: FieldSpec, token: String): Int {
        val index = spec.names.indexOf(token.uppercase())
        val number = if (index >= 0) spec.range.first + index else token.toInt()
        require(number in spec.range) { "${spec.name} value $token is out of range" }
        return number
    }
}
