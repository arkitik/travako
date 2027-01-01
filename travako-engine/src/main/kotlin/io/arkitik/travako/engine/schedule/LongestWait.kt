package io.arkitik.travako.engine.schedule

import java.time.Duration

/**
 * The longest delay, period or timeout the engine counts with: 100 years. Longer ones mean "never" in practice, but
 * overflow when they are added to a time, and a run whose next fire cannot be computed would be due again at once.
 */
internal object LongestWait {
    private val LIMIT: Duration = Duration.ofDays(36_500)

    fun cap(wait: Duration): Duration = minOf(wait, LIMIT)
}
