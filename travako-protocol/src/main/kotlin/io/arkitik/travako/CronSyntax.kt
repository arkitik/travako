package io.arkitik.travako

private class CronField(val name: String, val range: IntRange, val names: Map<String, Int> = emptyMap())

private val MONTHS = listOf("JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC")
private val WEEKDAYS = listOf("SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT")

private val FIELDS = listOf(
    CronField("second", 0..59),
    CronField("minute", 0..59),
    CronField("hour", 0..23),
    CronField("day", 1..31),
    CronField("month", 1..12, MONTHS.withIndex().associate { it.value to it.index + 1 }),
    CronField("weekday", 0..7, WEEKDAYS.withIndex().associate { it.value to it.index }),
)

private val QUESTION_FIELDS = setOf("day", "weekday")

private val WHITESPACE = Regex("\\s+")

/**
 * Checks the six-field cron format (`second minute hour day month weekday`) at job creation. The engine's `CronParser`
 * reads the same format; its test fails if the two stop agreeing.
 */
internal object CronSyntax {
    fun check(expression: String) {
        val parts = expression.trim().split(WHITESPACE)
        if (expression.isBlank() || parts.size != FIELDS.size) {
            invalid("cron expression", "must have 6 fields but was '$expression'")
        }
        FIELDS.zip(parts).forEach { (field, part) -> checkField(field, part) }
    }

    private fun checkField(field: CronField, part: String) {
        part.split(',').forEach { checkItem(field, it) }
    }

    private fun checkItem(field: CronField, item: String) {
        val pieces = item.split('/')
        if (pieces.size > 2) bad(field, item)
        if (pieces.size == 2 && (pieces[1].toIntOrNull() ?: 0) < 1) bad(field, item)
        checkBase(field, pieces[0], item)
    }

    private fun checkBase(field: CronField, base: String, item: String) {
        when (base) {
            "*" -> return
            "?" -> if (field.name !in QUESTION_FIELDS) bad(field, item)
            else -> checkRange(field, base, item)
        }
    }

    private fun checkRange(field: CronField, base: String, item: String) {
        val bounds = base.split('-').map { value(field, it) ?: bad(field, item) }
        if (bounds.size > 2 || (bounds.size == 2 && bounds[0] > bounds[1])) bad(field, item)
    }

    private fun value(field: CronField, token: String): Int? {
        val number = token.toIntOrNull() ?: field.names[token.uppercase()]
        return number?.takeIf { it in field.range }
    }

    private fun bad(field: CronField, item: String): Nothing =
        invalid("cron expression", "has an invalid ${field.name} field '$item'")
}
