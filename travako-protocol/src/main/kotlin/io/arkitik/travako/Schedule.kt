package io.arkitik.travako

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** When a job fires. Every variant validates itself on creation (data-model.md Schedule). */
sealed interface Schedule {
    /** Six-field Spring cron format; the zone defaults to UTC and is persisted. */
    data class Cron(val expression: String, val zone: ZoneId = ZoneOffset.UTC) : Schedule {
        init {
            CronSyntax.check(expression)
        }
    }

    /** The next fire is `scheduledAt + period`, never earlier than now. */
    data class FixedRate(val period: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule {
        init {
            requirePositive("period", period)
            requireNotNegative("initialDelay", initialDelay)
            requireWholeMillis("initialDelay", initialDelay)
        }
    }

    /** The next fire is `completionTime + delay`. */
    data class FixedDelay(val delay: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule {
        init {
            requirePositive("delay", delay)
            requireNotNegative("initialDelay", initialDelay)
            requireWholeMillis("initialDelay", initialDelay)
        }
    }

    /** Fires at `at` (a past instant means as soon as possible), then ends. */
    data class Once(val at: Instant) : Schedule

    companion object {
        @JvmStatic
        @JvmOverloads
        fun cron(expr: String, zone: ZoneId = ZoneOffset.UTC): Schedule = Cron(expr, zone)

        @JvmStatic
        fun every(period: Duration): Schedule = FixedRate(period)

        @JvmStatic
        fun afterEach(delay: Duration): Schedule = FixedDelay(delay)

        @JvmStatic
        fun once(at: Instant): Schedule = Once(at)
    }
}
