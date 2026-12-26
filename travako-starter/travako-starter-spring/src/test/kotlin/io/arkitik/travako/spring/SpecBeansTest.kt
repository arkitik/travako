package io.arkitik.travako.spring

import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import org.springframework.beans.factory.BeanInitializationException
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import org.springframework.context.annotation.Lazy
import java.util.concurrent.atomic.AtomicInteger
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

private fun spec(key: String, handler: String = "h") = JobSpec(key, handler, Schedule.every(Duration.ofHours(1)))

/** A single bean and a list entry with the same key and the same definition, plus one other job. */
@Configuration(proxyBeanMethods = false)
internal class SameTwice {
    @Bean
    fun first(): JobSpec = spec("dup")

    @Bean
    fun many(): List<JobSpec> = listOf(spec("dup"), spec("other"))
}

/** A single bean and a set entry with the same key and different definitions. */
@Configuration(proxyBeanMethods = false)
internal class DifferentTwice {
    @Bean
    fun first(): JobSpec = spec("dup", "one")

    @Bean
    fun many(): Set<JobSpec> = setOf(spec("dup", "two"))
}

/** Shapes that are not read, one that is, and a collection that holds no specs. */
@Configuration(proxyBeanMethods = false)
internal class OtherShapes {
    @Bean
    fun array(): Array<JobSpec> = arrayOf(spec("a"))

    @Bean
    fun map(): Map<String, JobSpec> = mapOf("m" to spec("m"))

    @Bean
    fun untyped(): List<*> = listOf(spec("u"))

    @Bean
    fun strings(): List<String> = listOf("x")

    @Bean
    fun supported(): List<JobSpec> = listOf(spec("ok"))
}

private val lazyCreated = AtomicInteger()

/** A lazy map of specs and a prototype list: neither may be created just to be inspected. */
@Configuration(proxyBeanMethods = false)
internal class LazyShapes {
    @Bean
    @Lazy
    fun lazyMap(): Map<String, JobSpec> = mapOf("l" to spec("l")).also { lazyCreated.incrementAndGet() }

    @Bean
    @org.springframework.context.annotation.Scope("prototype")
    fun prototypeList(): List<*> = listOf(spec("p")).also { lazyCreated.incrementAndGet() }
}

/** FR-005: one key is one job; shapes that are not read are named, not ignored silently. */
internal class SpecBeansTest {
    private val bare = ApplicationContextRunner()

    @Test
    fun `the same spec declared twice gives one job and a warning that names the key and both sources`() {
        val warnings = mutableListOf<String>()
        bare.withUserConfiguration(SameTwice::class.java).run { ctx ->
            assertEquals(listOf("dup", "other"), SpecBeans(ctx) { warnings += it }.specs().map { it.key })
        }
        assertEquals(1, warnings.size, warnings.toString())
        assertTrue("'dup'" in warnings.single() && "'first'" in warnings.single() && "'many'" in warnings.single())
    }

    @Test
    fun `the same spec declared twice starts the application with one job`() {
        memoryRunner().withUserConfiguration(SameTwice::class.java).run { ctx ->
            assertNull(ctx.startupFailure)
            assertNotNull(ctx.getBean(Travako::class.java).get("dup"))
            assertEquals(2, ctx.getBean(Travako::class.java).list().size)
        }
    }

    @Test
    fun `two different specs with one key fail the start and name the key and both sources`() {
        memoryRunner().withUserConfiguration(DifferentTwice::class.java).run { ctx ->
            val text = messages(ctx.startupFailure)
            assertNotNull(causeOf<BeanInitializationException>(ctx.startupFailure), text)
            assertTrue("'dup'" in text && "'first'" in text && "'many'" in text, text)
        }
    }

    @Test
    fun `arrays, maps and untyped collections of specs are named in a warning and not read`() {
        val warnings = mutableListOf<String>()
        bare.withUserConfiguration(OtherShapes::class.java).run { ctx ->
            val spec = SpecBeans(ctx) { warnings += it }
            assertEquals(listOf("ok"), spec.specs().map { it.key })
            spec.warnUnsupported()
        }
        val named = warnings.map { it.substringAfter("'").substringBefore("'") }.sorted()
        assertEquals(listOf("array", "map", "untyped"), named)
    }

    @Test
    fun `lazy and prototype beans are not created to look for unsupported specs`() {
        lazyCreated.set(0)
        val warnings = mutableListOf<String>()
        bare.withUserConfiguration(LazyShapes::class.java).run { ctx ->
            SpecBeans(ctx) { warnings += it }.warnUnsupported()
        }
        assertEquals(0, lazyCreated.get(), "a lazy or prototype bean was created")
        assertEquals(emptyList(), warnings)
    }
}
