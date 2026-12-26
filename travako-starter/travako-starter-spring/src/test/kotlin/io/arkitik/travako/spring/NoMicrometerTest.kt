package io.arkitik.travako.spring

import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import org.springframework.boot.test.context.FilteredClassLoader
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** SC-005: with Micrometer absent from the class loader the application starts normally and has no metrics. */
internal class NoMicrometerTest {
    @Test
    fun `an application without Micrometer starts and runs the scheduler`() {
        memoryRunner().withClassLoader(FilteredClassLoader("io.micrometer")).run { ctx ->
            assertNull(ctx.startupFailure)
            assertTrue(ctx.getBean(Travako::class.java) != null)
            assertEquals(emptyMap(), ctx.getBeansOfType(TravakoListener::class.java))
            assertTrue("travakoMetrics" !in ctx.beanDefinitionNames)
        }
    }

    @Test
    fun `with Micrometer on the class path and a registry the same application has the metrics listener`() {
        memoryRunner().withBean(io.micrometer.core.instrument.simple.SimpleMeterRegistry::class.java).run { ctx ->
            assertNull(ctx.startupFailure)
            assertTrue("travakoMetrics" in ctx.beanDefinitionNames)
        }
    }
}
