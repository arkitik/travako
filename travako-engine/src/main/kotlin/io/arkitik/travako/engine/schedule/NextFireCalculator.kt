package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant

/** Pure next-fire computation (design section 8); all time comes in as arguments. */
internal class NextFireCalculator(
    private val cron: CronNextFire = CronNextFire(),
    private val fixedRate: FixedRateNextFire = FixedRateNextFire(),
    private val fixedDelay: FixedDelayNextFire = FixedDelayNextFire(),
    private val once: OnceNextFire = OnceNextFire(),
) {
    private val firstFire = FirstFire(cron)

    fun first(schedule: Schedule, now: Instant): Instant? = firstFire.of(schedule, now)

    /** The fire after the run for [scheduledAt] that completed at [now]; null means no further fire. */
    fun next(schedule: Schedule, scheduledAt: Instant, now: Instant): Instant? = when (schedule) {
        is Schedule.Cron -> cron.after(schedule, maxOf(scheduledAt, now))
        is Schedule.FixedRate -> fixedRate.next(schedule, scheduledAt, now)
        is Schedule.FixedDelay -> fixedDelay.next(schedule, now)
        is Schedule.Once -> once.next()
    }
}
