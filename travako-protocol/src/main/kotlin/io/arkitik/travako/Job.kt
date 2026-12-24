package io.arkitik.travako

/** A unit of work. Returning normally means success; throwing means failure. */
public fun interface Job {
    /** Throw to signal failure. Returning normally means success. */
    public fun run(ctx: JobContext)
}
