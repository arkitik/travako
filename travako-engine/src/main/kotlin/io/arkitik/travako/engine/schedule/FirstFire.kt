package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant

/** The first fire of a newly created job: the next cron match, `now + initialDelay`, or the `Once` instant. */
internal object FirstFire {
    /** Null only for a cron expression that never matches. */
    fun of(schedule: Schedule, now: Instant): Instant? = when (schedule) {
        is Schedule.Cron -> CronNextFire.after(schedule, now)
        is Schedule.FixedRate -> now.plus(LongestWait.cap(schedule.initialDelay))
        is Schedule.FixedDelay -> now.plus(LongestWait.cap(schedule.initialDelay))
        is Schedule.Once -> schedule.at
    }
}
