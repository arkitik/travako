package io.arkitik.travako.engine.schedule

import java.time.Instant

/** A `Once` schedule has no fire after its run. */
internal object OnceNextFire {
    // Suppressed on purpose: "no further fire" is the whole rule, kept as a named object for the calculator's symmetry.
    @Suppress("FunctionOnlyReturningConstant")
    fun next(): Instant? = null
}
