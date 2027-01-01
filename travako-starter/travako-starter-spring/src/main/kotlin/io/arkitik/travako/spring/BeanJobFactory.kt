package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.engine.handler.ClassHandlers
import io.arkitik.travako.engine.handler.JobFactory
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.util.ClassUtils

/**
 * Resolves a class handler (`class:<FQCN>`, here the name without the prefix) that no registered handler answers: a
 * `Job` class that is a unique bean wins (FR-007); any other class is created only when its package is on the
 * allow-list; everything else is null, and the engine hands the job back and reports it.
 */
internal class BeanJobFactory(
    private val beans: ListableBeanFactory,
    private val instantiatePackages: List<String>,
) : JobFactory {
    // Suppressed on purpose: the spread runs once, at startup, with a handful of package names.
    @Suppress("SpreadOperator")
    private val allowed: JobFactory = ClassHandlers.allow(*instantiatePackages.toTypedArray())

    override fun create(jobClassName: String): Job? = bean(jobClassName) ?: allowed.create(jobClassName)

    private fun bean(className: String): Job? = jobClass(className)?.let { beans.getBeanProvider(it).getIfUnique() }

    /**
     * Whether [create] would give a job for [jobClassName], found out without creating one: the class is loaded
     * without being initialized, and a bean is only counted, never fetched (so a lazy bean is not built). Of several
     * beans [create] gives the `@Primary` one, which this does not see: the orphan gauge then counts a job that runs.
     */
    fun resolves(jobClassName: String): Boolean {
        val type = jobClass(jobClassName) ?: return false
        if (beans.getBeanNamesForType(type, true, false).size == 1) return true
        return instantiatePackages.any { jobClassName.startsWith("$it.") } && hasNoArgConstructor(type)
    }

    private fun hasNoArgConstructor(type: Class<*>): Boolean = type.declaredConstructors.any { it.parameterCount == 0 }

    // The class is loaded without initializing it: a name from stored data must not run any code of its own.
    private fun jobClass(className: String): Class<out Job>? = try {
        val type = ClassUtils.forName(className, ClassUtils.getDefaultClassLoader())
        if (Job::class.java.isAssignableFrom(type)) type.asSubclass(Job::class.java) else null
    } catch (_: ClassNotFoundException) {
        null
    } catch (_: LinkageError) {
        null
    }
}
