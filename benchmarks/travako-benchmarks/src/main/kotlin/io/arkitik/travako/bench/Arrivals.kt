package io.arkitik.travako.bench

import io.arkitik.travako.Job
import java.util.concurrent.CompletableFuture
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

private const val WAIT_SECONDS = 30L

/**
 * The runs of the jobs a scenario scheduled: [expect] a key before scheduling it, then [await] its run. The handler
 * completes the future of its job key, so the time is recorded before anyone is released.
 */
public class Arrivals {
    private val waiting = ConcurrentHashMap<String, CompletableFuture<Long>>()

    /** The handler to register: completes the future of the job it runs with the time it started. */
    public val handler: Job = Job { waiting[it.jobKey]?.complete(System.nanoTime()) }

    public fun expect(key: String) {
        waiting[key] = CompletableFuture()
    }

    /** The `System.nanoTime()` at which the handler of [key] started; fails if it did not run in time. */
    public fun await(key: String): Long = checkNotNull(waiting[key]).get(WAIT_SECONDS, TimeUnit.SECONDS)
}
