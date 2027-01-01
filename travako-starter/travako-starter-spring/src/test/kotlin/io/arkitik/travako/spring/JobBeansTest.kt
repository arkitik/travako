package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.spring.fixtures.CleanupJob
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.spring.fixtures.`ReportJob$$SpringCGLIB$$0`
import org.springframework.beans.factory.BeanInitializationException
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import org.springframework.beans.factory.support.RootBeanDefinition
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** FR-004 and FR-013: which names a job bean gets, and what happens when two beans want one name. */
internal class JobBeansTest {
    private val beans = DefaultListableBeanFactory()
    private val reportClass = "class:" + ReportJob::class.java.name

    @Test
    fun `a job bean is a handler under its bean name and under its class name`() {
        val job = ReportJob()
        beans.registerSingleton("daily-report", job)
        val handlers = JobBeans(beans).handlers()
        assertEquals(setOf("daily-report", reportClass), handlers.keys)
        assertSame(job, handlers["daily-report"])
        assertSame(job, handlers[reportClass])
    }

    @Test
    fun `a proxied bean is registered under the class that was proxied`() {
        beans.registerSingleton("daily-report", `ReportJob$$SpringCGLIB$$0`())
        assertTrue(reportClass in JobBeans(beans).handlers().keys)
    }

    @Test
    fun `two beans of one class are handlers by bean name only and a warning names both`() {
        beans.registerSingleton("first", ReportJob())
        beans.registerSingleton("second", `ReportJob$$SpringCGLIB$$0`())
        val logged = ByteArrayOutputStream()
        val stderr = System.err
        System.setErr(PrintStream(logged))
        val handlers = try { JobBeans(beans).handlers() } finally { System.setErr(stderr) }
        assertEquals(setOf("first", "second"), handlers.keys)
        val warning = logged.toString().lines().single { "WARN" in it }
        listOf("first", "second", reportClass).forEach { assertTrue(it in warning, warning) }
    }

    @Test
    fun `a bean named like the class handler of another bean fails the start and both are named`() {
        beans.registerSingleton("report", ReportJob())
        beans.registerSingleton(reportClass, CleanupJob())
        val failure = assertFailsWith<BeanInitializationException> { JobBeans(beans).handlers() }
        assertTrue("'report'" in failure.message.orEmpty(), failure.message)
        assertTrue("'$reportClass'" in failure.message.orEmpty(), failure.message)
    }

    @Test
    fun `beans of different classes are all registered`() {
        beans.registerSingleton("report", ReportJob())
        beans.registerSingleton("cleanup", CleanupJob())
        assertEquals(4, JobBeans(beans).handlers().size)
    }

    @Test
    fun `a prototype bean is skipped and the singletons still register`() {
        beans.registerSingleton("report", ReportJob())
        val prototype = RootBeanDefinition(CleanupJob::class.java).apply { scope = "prototype" }
        beans.registerBeanDefinition("cleanup", prototype)
        assertEquals(setOf("report", reportClass), JobBeans(beans).handlers().keys)
    }

    @Test
    fun `a lambda job bean is registered under its bean name`() {
        beans.registerSingleton("inline", Job { })
        assertTrue("inline" in JobBeans(beans).handlers().keys)
    }
}
