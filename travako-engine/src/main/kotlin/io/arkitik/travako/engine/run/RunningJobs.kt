package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.loop.RunningWork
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

    /** Shutdown: tells every run to stop and interrupts its thread. */
    fun cancelAll() = runs.forEach {
        it.shutDown()
        it.interrupt()
    }

    fun current(): List<RunningWork> = runs.toList()
}
