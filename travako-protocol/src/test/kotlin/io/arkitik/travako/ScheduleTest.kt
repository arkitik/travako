package io.arkitik.travako

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource

internal class ScheduleTest {
    @ParameterizedTest
    @ValueSource(
        strings = [
            "0 0 2 * * *", "*/10 * * * * *", "0 0 0 1 JAN MON", "0 15 10 ? * MON-FRI",
            "0 0 8-18/2 * * 1,3,5", "59 59 23 31 12 7", "0 0 0 ? * SUN",
        ],
    )
    fun `cron accepts valid expressions`(expression: String) {
        assertEquals(expression, Schedule.cron(expression).let { (it as Schedule.Cron).expression })
    }

    @ParameterizedTest
    @ValueSource(
        strings = [
            "", "   ", "* * * * *", "* * * * * * *", "60 * * * * *", "* 60 * * * *", "* * 24 * * *",
            "* * * 0 * *", "* * * 32 * *", "* * * * 13 *", "* * * * * 8", "* * * * * FUNDAY",
            "*/0 * * * * *", "5-1 * * * * *", "a * * * * *", "? * * * * *", "* * * * ? *",
        ],
    )
    fun `cron rejects malformed expressions and names the field`(expression: String) {
        val error = assertFailsWith<InvalidJobSpec> { Schedule.cron(expression) }
        assertTrue(error.message!!.contains("cron"), error.message)
    }

    @Test
    fun `cron zone defaults to UTC and keeps the given zone`() {
        assertEquals(ZoneOffset.UTC, Schedule.Cron("0 0 2 * * *").zone)
        assertEquals(ZoneId.of("Asia/Amman"), Schedule.Cron("0 0 2 * * *", ZoneId.of("Asia/Amman")).zone)
    }

    @Test
    fun `fixed rate needs a positive period and a non-negative initial delay`() {
        assertEquals(Duration.ZERO, (Schedule.every(Duration.ofSeconds(1)) as Schedule.FixedRate).initialDelay)
        assertFailsWith<InvalidJobSpec> { Schedule.every(Duration.ZERO) }
        assertFailsWith<InvalidJobSpec> { Schedule.every(Duration.ofSeconds(-1)) }
        assertFailsWith<InvalidJobSpec> { Schedule.FixedRate(Duration.ofSeconds(1), Duration.ofSeconds(-1)) }
    }

    @Test
    fun `fixed delay needs a positive delay and a non-negative initial delay`() {
        assertEquals(Duration.ZERO, (Schedule.afterEach(Duration.ofSeconds(1)) as Schedule.FixedDelay).initialDelay)
        assertFailsWith<InvalidJobSpec> { Schedule.afterEach(Duration.ZERO) }
        assertFailsWith<InvalidJobSpec> { Schedule.afterEach(Duration.ofMillis(-1)) }
        assertFailsWith<InvalidJobSpec> { Schedule.FixedDelay(Duration.ofSeconds(1), Duration.ofSeconds(-1)) }
    }

    @Test
    fun `once accepts any instant including the past`() {
        assertEquals(Instant.EPOCH, (Schedule.once(Instant.EPOCH) as Schedule.Once).at)
    }

    @Test
    fun `invalid job spec is a travako exception and the message names the field`() {
        val error = assertFailsWith<TravakoException> { Schedule.every(Duration.ZERO) }
        assertTrue(error.message!!.contains("period"))
    }

    @Test
    fun `initial delays must be whole milliseconds, since that is how they are stored`() {
        val second = Duration.ofSeconds(1)
        listOf(Duration.ofNanos(500_000), Duration.ofNanos(1_500_000)).forEach {
            assertFailsWith<InvalidJobSpec> { Schedule.FixedRate(second, it) }
            assertFailsWith<InvalidJobSpec> { Schedule.FixedDelay(second, it) }
        }
        Schedule.FixedRate(second, Duration.ZERO)
        Schedule.FixedDelay(second, Duration.ofMillis(1))
    }
}
