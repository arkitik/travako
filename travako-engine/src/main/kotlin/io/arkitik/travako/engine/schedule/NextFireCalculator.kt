package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant

/** Pure next-fire computation (design section 8); all time comes in as arguments. */
internal object NextFireCalculator {
    fun first(schedule: Schedule, now: Instant): Instant? = FirstFire.of(schedule, now)

    /** The fire after the run for [scheduledAt] that completed at [now]; null means no further fire. */
    fun next(schedule: Schedule, scheduledAt: Instant, now: Instant): Instant? = when (schedule) {
        is Schedule.Cron -> CronNextFire.after(schedule, maxOf(scheduledAt, now))
        is Schedule.FixedRate -> FixedRateNextFire.next(schedule, scheduledAt, now)
        is Schedule.FixedDelay -> FixedDelayNextFire.next(schedule, now)
        is Schedule.Once -> OnceNextFire.next()
    }
}
