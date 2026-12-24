package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobContext

/** A run in progress that a loop may cancel. The run package implements it; the loop package only sees this. */
internal interface RunningWork : JobContext {
    /** Sets `isCancelled`; the job stops at its next safe point. */
    fun cancel()
}

internal fun interface RunningSource {
    fun current(): List<RunningWork>
}
