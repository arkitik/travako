package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Duration
import java.time.Instant

/** `scheduledAt + k * period` for the smallest k that is after now, so a late node causes no catch-up burst. */
internal object FixedRateNextFire {
    fun next(schedule: Schedule.FixedRate, scheduledAt: Instant, now: Instant): Instant {
        val period = LongestWait.cap(schedule.period)
        val first = scheduledAt.plus(period)
        if (first.isAfter(now)) return first
        val missed = Duration.between(scheduledAt, now).dividedBy(period)
        return scheduledAt.plus(period.multipliedBy(missed + 1))
    }
}
