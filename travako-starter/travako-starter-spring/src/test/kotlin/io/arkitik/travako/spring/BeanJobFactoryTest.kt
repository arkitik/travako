package io.arkitik.travako.spring

import io.arkitik.travako.spring.fixtures.AllowedJob
import io.arkitik.travako.spring.fixtures.CleanupJob
import io.arkitik.travako.spring.fixtures.NotAJob
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.spring.fixtures.Runs
import org.springframework.beans.factory.support.DefaultListableBeanFactory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** FR-007: class handlers resolve to beans first, other classes only from allow-listed packages. */
internal class BeanJobFactoryTest {
    private val beans = DefaultListableBeanFactory()
    private val fixtures = "io.arkitik.travako.spring.fixtures"

    @Test
    fun `a job class that is a unique bean gives that bean`() {
        val bean = ReportJob()
        beans.registerSingleton("report", bean)
        assertSame(bean, BeanJobFactory(beans, emptyList()).create(ReportJob::class.java.name))
    }

    @Test
    fun `a class that is not a bean is created only when its package is allowed`() {
        val created = BeanJobFactory(beans, listOf(fixtures)).create(AllowedJob::class.java.name)
        assertTrue(created is AllowedJob)
        assertNull(BeanJobFactory(beans, emptyList()).create(AllowedJob::class.java.name))
        assertNull(BeanJobFactory(beans, listOf("com.other")).create(AllowedJob::class.java.name))
    }

    @Test
    fun `a class that is not a job and a class that does not exist give null even in an allowed package`() {
        val factory = BeanJobFactory(beans, listOf(fixtures, "java"))
        assertNull(factory.create(NotAJob::class.java.name))
        assertNull(factory.create("java.lang.String"))
        assertNull(factory.create("$fixtures.DoesNotExist"))
    }

    @Test
    fun `two beans of the class are not unique, so only the allow-list can create it`() {
        beans.registerSingleton("a", CleanupJob())
        beans.registerSingleton("b", CleanupJob())
        assertNull(BeanJobFactory(beans, emptyList()).create(CleanupJob::class.java.name))
        val created = BeanJobFactory(beans, listOf(fixtures)).create(CleanupJob::class.java.name)
        assertIs<CleanupJob>(created)
    }

    @Test
    fun `resolves tells what create would give without creating it`() {
        val before = Runs.allowed.get()
        beans.registerSingleton("report", ReportJob())
        val factory = BeanJobFactory(beans, listOf(fixtures))
        assertTrue(factory.resolves(ReportJob::class.java.name), "a unique bean")
        assertTrue(factory.resolves(AllowedJob::class.java.name), "an allow-listed class")
        assertTrue(!BeanJobFactory(beans, emptyList()).resolves(AllowedJob::class.java.name))
        assertTrue(!factory.resolves(NotAJob::class.java.name))
        assertTrue(!factory.resolves("$fixtures.DoesNotExist"))
        assertEquals(before, Runs.allowed.get())
    }

    @Test
    fun `resolves does not initialize the class`() {
        InitProbe.initialized = false
        BeanJobFactory(beans, listOf(InitProbe::class.java.name)).resolves(InitProbe.Probed::class.java.name)
        assertTrue(!InitProbe.initialized)
    }

    @Test
    fun `loading a class name from data does not run its static initializer`() {
        InitProbe.initialized = false
        BeanJobFactory(beans, emptyList()).create(InitProbe.Probed::class.java.name)
        assertTrue(!InitProbe.initialized)
    }
}

/** Records whether [Probed] was initialized; a factory that initializes classes would flip the flag. */
internal object InitProbe {
    @Volatile var initialized = false

    class Probed : io.arkitik.travako.Job {
        override fun run(ctx: io.arkitik.travako.JobContext) = Unit

        companion object {
            init {
                initialized = true
            }
        }
    }
}
