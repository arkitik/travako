package io.arkitik.travako.spring.fixtures

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import java.util.concurrent.atomic.AtomicInteger

/** How many times each fixture job ran, across the test JVM; tests compare before and after. */
internal object Runs {
    val report = AtomicInteger()
    val allowed = AtomicInteger()
}

/** A job that is a bean in the tests. */
internal open class ReportJob : Job {
    override fun run(ctx: JobContext) {
        Runs.report.incrementAndGet()
    }
}

/** A second bean class, to tell two beans apart. */
internal class CleanupJob : Job {
    override fun run(ctx: JobContext) = Unit
}

/** Stands for the class behind a CGLIB proxy: Spring names such classes `Original$$SpringCGLIB$$0`. */
// Suppressed: this exact name is what Spring gives a CGLIB proxy class, and ClassUtils.getUserClass relies on it.
@Suppress("ClassNaming")
internal class `ReportJob$$SpringCGLIB$$0` : ReportJob()

/** A job class that is not a bean; it can be created by reflection when its package is on the allow-list. */
internal class AllowedJob : Job {
    override fun run(ctx: JobContext) {
        Runs.allowed.incrementAndGet()
    }
}

/** Not a job at all. */
internal class NotAJob
