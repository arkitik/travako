package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job

/** Resolves `class:<FQCN>` handlers on a node that has no handler registered under that name. */
public fun interface JobFactory {
    /** Returns the job for [jobClassName], or null if this node cannot run it. */
    public fun create(jobClassName: String): Job?
}
