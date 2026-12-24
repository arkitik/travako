package io.arkitik.travako.engine.schedule

import io.arkitik.travako.Schedule
import java.time.Instant

/** The completion time plus the delay. */
internal class FixedDelayNextFire {
    fun next(schedule: Schedule.FixedDelay, completedAt: Instant): Instant = completedAt.plus(schedule.delay)
}
