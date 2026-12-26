package io.arkitik.travako.liquibase

private const val WEEKDAY_FIELD = 5
private const val FIELD_COUNT = 6
private const val MONDAY = 1
private const val SATURDAY = 6
private const val SUNDAY = 7
private val SPACES = Regex("\\s+")
private val NAMES = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN")

/**
 * Spring (v3) and the v4 parser read the weekday field differently once it has a range or a step: Spring reads SUN as 7
 * and `7` at the start of a range as 0 (`7-MON` is Sunday and Monday), and a step counts from Monday (`*` / 2 is
 * Monday, Wednesday, Friday and Sunday); v4 counts from Sunday and rejects `7-x`. So every weekday field that is not
 * plainly the same in both is written as the explicit list of days Spring would use, with Sunday as 7. The rule is
 * the one v3 ran on (Spring 6.2.8 and 7.0.6, `BitsCronField`), kept on purpose: `7` at the start of any range is 0,
 * also in `7-7`, `7-SUN` and `SUN-SUN`, which therefore run on every day, as they did in v3 (Spring 7.0.11 changed
 * that). `CronRewriteTest` compares it with Spring 7.0.6's `CronExpression` over every weekday field it can build
 * from the names, the numbers 0 to 7, ranges, steps and lists.
 */
internal object CronRewrite {
    /** [expression] with its weekday field in explicit days when v4 would read it differently; else unchanged. */
    fun weekdayDays(expression: String): String {
        val parts = expression.trim().split(SPACES)
        val field = parts.getOrNull(WEEKDAY_FIELD)?.takeIf { parts.size == FIELD_COUNT && !isPlain(it) }
        val days = field?.let(::springDays) ?: return expression
        return (parts.take(WEEKDAY_FIELD) + days.sorted().joinToString(",")).joinToString(" ")
    }

    // Plain: `*`, `?`, and lists of single days or of ranges inside Monday to Saturday, without a step.
    private fun isPlain(field: String): Boolean = field == "*" || field == "?" || field.split(',').all(::plainItem)

    private fun plainItem(item: String): Boolean {
        if ('/' in item) return false
        val (min, max) = ends(item) ?: return false
        return '-' !in item || (min in MONDAY..SATURDAY && max in min..SATURDAY)
    }

    /** The days Spring runs on for [field], 1 (Monday) to 7 (Sunday), or null when it is not a plain Spring field. */
    fun springDays(field: String): Set<Int>? {
        val days = mutableSetOf<Int>()
        for (item in field.split(',')) days += (springItem(item) ?: return null)
        return days.map { if (it == 0) SUNDAY else it }.toSet()
    }

    private fun springItem(item: String): Set<Int>? {
        val base = item.substringBefore('/')
        val stepped = '/' in item
        val step = if (stepped) item.substringAfter('/').toIntOrNull() else 1
        val range = range(base)
        if (step == null || step < 1 || range == null) return null
        val last = if (stepped && '-' !in base) SUNDAY else range.last
        return (range.first..last step step).toSet()
    }

    private fun range(text: String): IntRange? {
        if (text == "*" || text == "?") return MONDAY..SUNDAY
        val (min, max) = ends(text) ?: return null
        val start = if (min == SUNDAY) 0 else min
        return if (start <= max) start..max else null
    }

    // The two ends of `a-b`, or the one value twice for `a`.
    private fun ends(text: String): Pair<Int, Int>? {
        val ends = text.split('-').map { value(it) }
        val min = ends.first()
        val max = if (ends.size == 1) min else ends.getOrNull(1)
        return if (ends.size <= 2 && min != null && max != null) min to max else null
    }

    private fun value(text: String): Int? {
        val name = text.uppercase()
        val number = NAMES.indexOf(name).takeIf { it >= 0 }?.plus(1) ?: name.toIntOrNull()
        return number?.takeIf { it in 0..SUNDAY }
    }
}
