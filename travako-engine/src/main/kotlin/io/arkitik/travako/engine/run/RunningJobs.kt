package io.arkitik.travako.engine.run

import java.util.concurrent.ConcurrentHashMap

/** The runs in progress on this node. */
internal class RunningJobs {
    private val runs = ConcurrentHashMap.newKeySet<RunContext>()

    fun add(ctx: RunContext) {
        runs.add(ctx)
    }

    fun remove(ctx: RunContext) {
        runs.remove(ctx)
    }

    fun count(): Int = runs.size

    fun cancelAll() = runs.forEach { it.cancel() }
}
