package io.arkitik.travako.engine.run

import io.arkitik.travako.JobSpec
import java.time.Instant

/** Retry delay: `JobSpec.backoff` times the failed tries so far (design section 8, data-model JobSpec.backoff). */
internal class Backoff {
    /** When the retry after the [tries]-th failed try is due, counted from [now]. */
    fun retryAt(spec: JobSpec, tries: Int, now: Instant): Instant = now.plus(spec.backoff.multipliedBy(tries.toLong()))
}
