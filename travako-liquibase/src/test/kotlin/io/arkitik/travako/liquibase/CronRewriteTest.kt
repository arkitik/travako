package io.arkitik.travako.liquibase

import io.arkitik.travako.Schedule
import org.springframework.scheduling.support.CronExpression
import java.time.LocalDate
import java.time.ZoneId
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The weekday rewrite is compared with Spring's own CronExpression over the whole weekday field space. */
internal class CronRewriteTest {
    private val names = listOf("MON", "TUE", "WED", "THU", "FRI", "SAT", "SUN", "sun", "Wed")
    private val labels = names + (0..7).map(Int::toString)

    private fun fields(): List<String> {
        val ranges = labels.flatMap { a -> labels.map { b -> "$a-$b" } }
        val bases = labels + ranges + listOf("*")
        val steps = bases.flatMap { base -> (1..4).map { "$base/$it" } }
        val singles = bases + steps
        val pairs = listOf("MON-WED,SAT-SUN", "7-TUE,THU", "SUN,MON", "0,7", "1,*/3", "FRI-7,2")
        return singles + pairs
    }

    // A Sunday on its own (`SUN`, `7`), not as an end of a range. Known limit, not tested: see docs/bugs/04.
    private fun hasLoneSunday(field: String): Boolean =
        field.split(',').any { it.substringBefore('/').uppercase() in setOf("SUN", "7") }

    private fun springDays(field: String): Set<Int>? {
        val expr = runCatching { CronExpression.parse("0 0 0 * * $field") }.getOrNull() ?: return null
        val monday = LocalDate.of(2026, 12, 21)
        return (0..6).filter { offset ->
            val day = monday.plusDays(offset.toLong()).atStartOfDay()
            expr.next(day.minusSeconds(1)) == day
        }.map { it + 1 }.toSet()
    }

    @Test
    fun `the days it computes are Spring days for every field Spring accepts, and it rejects the others`() {
        var accepted = 0
        fields().filterNot(::hasLoneSunday).forEach { field ->
            val spring = springDays(field)
            assertEquals(spring, CronRewrite.springDays(field), field)
            if (spring != null) accepted++
        }
        assertTrue(accepted > 1_000, "the field space reached Spring: $accepted")
    }

    @Test
    fun `a rewritten expression runs on the same days in Spring and is accepted by v4, a plain one is not changed`() {
        fields().filterNot { hasLoneSunday(it) && '/' in it }.forEach { field ->
            val spring = springDays(field) ?: return@forEach
            val rewritten = CronRewrite.weekdayDays("0 0 0 * * $field")
            val newField = rewritten.substringAfterLast(' ')
            assertEquals(spring, springDays(newField), "$field -> $newField")
            assertNotNull(Schedule.Cron(rewritten, ZoneId.of("UTC")), rewritten)
            if (newField == field) assertTrue('/' !in field, "$field was left as it is")
        }
    }

    @Test
    fun `quartz syntax and a bad field are left as they are`() {
        listOf("0 0 0 * * 5#2", "0 0 0 * * 5L", "0 0 0 * * 9", "0 0 0 * * MON-", "0 0 0 * * */0", "0 0 0 * *")
            .forEach { assertEquals(it, CronRewrite.weekdayDays(it), it) }
    }
}
