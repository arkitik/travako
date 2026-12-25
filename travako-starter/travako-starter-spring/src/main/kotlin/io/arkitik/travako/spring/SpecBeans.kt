package io.arkitik.travako.spring

import io.arkitik.travako.JobSpec
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.BeanInitializationException
import org.springframework.beans.factory.ListableBeanFactory
import org.springframework.beans.factory.config.SingletonBeanRegistry
import org.springframework.context.ApplicationContext
import org.springframework.core.ResolvableType

private val log = LoggerFactory.getLogger(SpecBeans::class.java)
private val SPEC_COLLECTIONS = ResolvableType.forClassWithGenerics(Collection::class.java, JobSpec::class.java)
private val SPEC_ARRAYS = ResolvableType.forArrayComponent(ResolvableType.forClass(JobSpec::class.java))

/**
 * Finds the declared jobs: every `JobSpec` bean and every element of a `List<JobSpec>` or `Set<JobSpec>` bean (FR-005).
 * One key is one job: the same spec declared twice is merged with a WARN, two different specs with one key stop the
 * start and name both sources. Arrays, maps and collections whose element type is not declared as `JobSpec` are not
 * read; [warnUnsupported] says so, naming the bean, instead of ignoring them silently.
 */
internal class SpecBeans(
    private val beans: ListableBeanFactory,
    private val warn: (String) -> Unit = { log.warn(it) },
) {
    /** One spec per key, in bean order. */
    fun specs(): List<JobSpec> {
        val byKey = linkedMapOf<String, Pair<JobSpec, String>>()
        declared().forEach { (spec, source) -> merge(byKey, spec, source) }
        return byKey.values.map { it.first }
    }

    /**
     * Names the singleton beans that hold `JobSpec`s in a shape that is not read. Call when all singletons exist.
     * Only beans that already exist are inspected: a lazy or prototype bean is never created just to be looked at.
     */
    fun warnUnsupported() {
        holders().filter { created(it) && holdsSpecs(beans.getBean(it)) }.forEach {
            warn(
                "Bean '$it' holds job specs but is not a JobSpec, List<JobSpec> or Set<JobSpec>: its specs are " +
                    "ignored (arrays, maps and untyped collections are not supported)",
            )
        }
    }

    private fun declared(): List<Pair<JobSpec, String>> {
        val single = beans.getBeanNamesForType(JobSpec::class.java, true, false)
            .map { beans.getBean(it, JobSpec::class.java) to "bean '$it'" }
        val listed = beans.getBeanNamesForType(SPEC_COLLECTIONS, true, false).flatMap { name ->
            (beans.getBean(name) as Collection<*>).filterIsInstance<JobSpec>().map { it to "bean '$name'" }
        }
        return single + listed
    }

    private fun merge(byKey: MutableMap<String, Pair<JobSpec, String>>, spec: JobSpec, source: String) {
        val first = byKey[spec.key]
        when {
            first == null -> byKey[spec.key] = spec to source
            first.first == spec -> warn(
                "The job '${spec.key}' is declared twice with the same definition (${first.second} and $source); " +
                    "one job is created",
            )
            else -> throw BeanInitializationException(
                "The job key '${spec.key}' is declared twice with different definitions, in ${first.second} and " +
                    "$source; give one of them another key or remove it",
            )
        }
    }

    private fun holders(): Set<String> {
        val supported = beans.getBeanNamesForType(SPEC_COLLECTIONS, false, false).toSet()
        val others = beans.getBeanNamesForType(Map::class.java, false, false).toSet() +
            beans.getBeanNamesForType(Collection::class.java, false, false)
        return (others - supported) + beans.getBeanNamesForType(SPEC_ARRAYS, false, false)
    }

    private fun created(name: String): Boolean {
        val registry = when (beans) {
            is SingletonBeanRegistry -> beans
            is ApplicationContext -> beans.autowireCapableBeanFactory as? SingletonBeanRegistry
            else -> null
        }
        return registry?.containsSingleton(name) ?: true
    }

    private fun holdsSpecs(bean: Any?): Boolean = when (bean) {
        is Map<*, *> -> bean.values.any { it is JobSpec }
        is Collection<*> -> bean.any { it is JobSpec }
        is Array<*> -> bean.any { it is JobSpec }
        else -> false
    }
}
