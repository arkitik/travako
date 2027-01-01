package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import io.arkitik.travako.engine.schedule.LongestWait
import java.time.Instant

/** Retry delay: `JobSpec.backoff` times the failed tries so far (design section 8, data-model JobSpec.backoff). */
internal class Backoff {
    /** When the retry after the [tries]-th failed try is due, counted from [now]. */
    fun retryAt(spec: JobSpec, tries: Int, now: Instant): Instant {
        // Capped before it is multiplied as well, since the product may overflow too.
        val delay = LongestWait.cap(spec.backoff).multipliedBy(tries.toLong())
        return now.plus(LongestWait.cap(delay))
    }
}
