package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job

/** Ready-made [JobFactory] for standalone use. */
public object ClassHandlers {
    /**
     * Creates jobs by no-argument constructor, only for classes inside the given packages that implement [Job]. The
     * job row is data in a shared table, so it must never select an arbitrary class.
     */
    @JvmStatic
    public fun allow(vararg packages: String): JobFactory {
        val allowed = packages.toList()
        return JobFactory { name -> if (allowed.any { name.startsWith("$it.") }) instantiate(name) else null }
    }

    private fun instantiate(className: String): Job? = try {
        val type = Class.forName(className, false, Thread.currentThread().contextClassLoader ?: javaClass.classLoader)
        if (Job::class.java.isAssignableFrom(type)) type.getDeclaredConstructor().newInstance() as Job else null
    } catch (_: ReflectiveOperationException) {
        null
    } catch (_: LinkageError) {
        null
    }
}
