package io.arkitik.travako

/** A unit of work. Returning normally means success; throwing means failure. */
fun interface Job {
    /** Throw to signal failure. Returning normally means success, unless the run was cut short (see [JobContext]). */
    fun run(ctx: JobContext)
}
