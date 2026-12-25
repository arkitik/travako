package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.Travako
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanInitializationException
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.util.ClassUtils

private const val CLASS_HANDLER_PREFIX = "class:"

/**
 * Finds the `Job` beans and registers each as a handler under its bean name and under `class:<user class name>`
 * (FR-004). Two beans that would take one handler name stop the start and are both named (FR-013); a bean that is not
 * a singleton is skipped with a warning, since a handler is one instance.
 */
internal class JobBeans(private val beans: ListableBeanFactory) {
    private val log = LoggerFactory.getLogger(JobBeans::class.java)

    fun registerIn(travako: Travako) {
        handlers().forEach { (name, job) -> travako.registerHandler(name, job) }
        SpecBeans(beans).warnUnsupported()
    }

    /** Handler name to job, in bean order; fails on a name that two beans want. */
    fun handlers(): Map<String, Job> {
        val owners = linkedMapOf<String, String>()
        val jobs = linkedMapOf<String, Job>()
        for ((beanName, job) in singletons()) {
            for (handler in listOf(beanName, CLASS_HANDLER_PREFIX + ClassUtils.getUserClass(job).name)) {
                claim(owners, handler, beanName)
                jobs[handler] = job
            }
        }
        return jobs
    }

    private fun claim(owners: MutableMap<String, String>, handler: String, beanName: String) {
        val other = owners.put(handler, beanName)
        if (other != null && other != beanName) throw duplicate(handler, other, beanName)
    }

    private fun singletons(): List<Pair<String, Job>> =
        beans.getBeanNamesForType(Job::class.java, true, false).mapNotNull { name ->
            if (beans.isSingleton(name)) {
                name to beans.getBean(name, Job::class.java)
            } else {
                log.warn("Job bean '{}' is not a singleton, so it is not registered as a handler (unsupported)", name)
                null
            }
        }

    private fun duplicate(handler: String, first: String, second: String) = BeanInitializationException(
        "The handler name '$handler' is taken by two job beans, '$first' and '$second'; give each bean its own " +
            "name and class",
    )
}
