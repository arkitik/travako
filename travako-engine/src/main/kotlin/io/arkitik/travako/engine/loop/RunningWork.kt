package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobContext

/** A run in progress that a loop may cancel. The run package implements it; the loop package only sees this. */
internal interface RunningWork : JobContext {
    /** Sets `isCancelled`; the job stops at its next safe point. */
    fun cancel()

    /** `System.nanoTime` from before the claim was requested: the lease is not older than this. */
    val leasedAt: Long

    /** Cancels the run because its lease can no longer be trusted; true only the first time. */
    fun loseLease(): Boolean
}

internal fun interface RunningSource {
    fun current(): List<RunningWork>
}
