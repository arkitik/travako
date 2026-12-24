package io.arkitik.travako

import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset

/** When a job fires. Every variant validates itself on creation (data-model.md Schedule). */
public sealed interface Schedule {
    /** Six-field Spring cron format; the zone defaults to UTC and is persisted. */
    public data class Cron(val expression: String, val zone: ZoneId = ZoneOffset.UTC) : Schedule {
        init {
            CronSyntax.check(expression)
        }
    }

    /** The next fire is `scheduledAt + period`, never earlier than now. */
    public data class FixedRate(val period: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule {
        init {
            requirePositive("period", period)
            requireNotNegative("initialDelay", initialDelay)
        }
    }

    /** The next fire is `completionTime + delay`. */
    public data class FixedDelay(val delay: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule {
        init {
            requirePositive("delay", delay)
            requireNotNegative("initialDelay", initialDelay)
        }
    }

    /** Fires at `at` (a past instant means as soon as possible), then ends. */
    public data class Once(val at: Instant) : Schedule

    public companion object {
        @JvmStatic
        @JvmOverloads
        public fun cron(expr: String, zone: ZoneId = ZoneOffset.UTC): Schedule = Cron(expr, zone)

        @JvmStatic
        public fun every(period: Duration): Schedule = FixedRate(period)

        @JvmStatic
        public fun afterEach(delay: Duration): Schedule = FixedDelay(delay)

        @JvmStatic
        public fun once(at: Instant): Schedule = Once(at)
    }
}
