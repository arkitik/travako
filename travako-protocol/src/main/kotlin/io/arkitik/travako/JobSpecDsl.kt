package io.arkitik.travako

/** Kotlin DSL: `jobSpec("nightly", "daily-report") { schedule(Schedule.cron("0 0 2 * * *")) }`. */
public fun jobSpec(key: String, handler: String, block: JobSpec.Builder.() -> Unit): JobSpec =
    JobSpec.builder(key, handler).apply(block).build()

/** Kotlin DSL for a class handler: the handler is `class:<FQCN of T>`. */
public inline fun <reified T : Job> jobSpec(key: String, block: JobSpec.Builder.() -> Unit): JobSpec =
    JobSpec.forClass(key, T::class.java).apply(block).build()
