package io.arkitik.travako.engine.handler

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import kotlin.test.Test
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class SampleJob : Job {
    override fun run(ctx: JobContext) = Unit
}

internal class NotAJob

internal class ClassHandlersTest {
    private val factory = ClassHandlers.allow("io.arkitik.travako.engine.handler")

    @Test
    fun `creates an allowed job class`() {
        assertTrue(factory.create(SampleJob::class.java.name) is SampleJob)
    }

    @Test
    fun `refuses classes outside the allowed packages`() {
        assertNull(ClassHandlers.allow("com.other").create(SampleJob::class.java.name))
    }

    @Test
    fun `refuses classes that are not jobs and unknown classes`() {
        assertNull(factory.create(NotAJob::class.java.name))
        assertNull(factory.create("io.arkitik.travako.engine.handler.Missing"))
        assertNotNull(factory.create(SampleJob::class.java.name))
    }
}
