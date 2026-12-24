package io.arkitik.travako.engine.loop

import java.time.Duration

/** A periodic activity. [tick] does the work and returns how long to wait before the next tick. */
internal fun interface Loop {
    fun tick(): Duration
}
