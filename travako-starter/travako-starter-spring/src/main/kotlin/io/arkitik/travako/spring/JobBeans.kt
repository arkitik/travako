package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.Travako
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanInitializationException
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.util.ClassUtils

internal const val CLASS_HANDLER_PREFIX = "class:"

/**
 * Finds the `Job` beans and registers each as a handler under its bean name and under `class:<user class name>`
 * (FR-004). Beans that share a class get their bean names only, with a warning: a job of that class name would not say
 * which one it means. A bean whose name is the class handler of another bean stops the start and both are named
 * (FR-013); a bean that is not a singleton is skipped with a warning, since a handler is one instance.
 */
internal class JobBeans(private val beans: ListableBeanFactory) {
    private val log = LoggerFactory.getLogger(JobBeans::class.java)

    fun registerIn(travako: Travako) {
        handlers().forEach { (name, job) -> travako.registerHandler(name, job) }
        SpecBeans(beans).warnUnsupported()
    }

    /** Handler name to job: the bean names first, then the class names. */
    fun handlers(): Map<String, Job> {
        val jobs = singletons()
        val byClass = jobs.entries.groupBy { CLASS_HANDLER_PREFIX + ClassUtils.getUserClass(it.value).name }
        return jobs + byClass.filter { (handler, sharing) -> isUnique(handler, sharing.map { it.key }, jobs.keys) }
            .mapValues { (_, sharing) -> sharing.single().value }
    }

    private fun isUnique(handler: String, sharing: List<String>, beanNames: Set<String>): Boolean {
        if (sharing.size == 1) {
            if (handler in beanNames && handler != sharing.single()) throw duplicate(handler, sharing.single())
            return true
        }
        log.warn(
            "Job beans {} share one class, so '{}' is not registered; schedule their jobs by bean name, " +
                "or a job of that class waits without a handler",
            sharing, handler,
        )
        return false
    }

    private fun singletons(): Map<String, Job> =
        beans.getBeanNamesForType(Job::class.java, true, false).mapNotNull { name ->
            if (beans.isSingleton(name)) {
                name to beans.getBean(name, Job::class.java)
            } else {
                log.warn("Job bean '{}' is not a singleton, so it is not registered as a handler (unsupported)", name)
                null
            }
        }.toMap()

    private fun duplicate(handler: String, beanName: String) = BeanInitializationException(
        "The job bean '$handler' is named like the class handler of the job bean '$beanName'; rename it",
    )
}
