package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.jobSpec
import io.arkitik.travako.spring.fixtures.AllowedJob
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.spring.fixtures.Runs
import org.springframework.boot.WebApplicationType
import org.springframework.boot.autoconfigure.EnableAutoConfiguration
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Configuration
import java.time.Duration
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList
import javax.sql.DataSource
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The missing events of the listener bean of [EndToEndApp], shared by the contexts of one test. */
internal val missingHandlers = CopyOnWriteArrayList<String>()

/** A small application: a data source, a job bean, a job-description bean and a listener. */
@Configuration(proxyBeanMethods = false)
@EnableAutoConfiguration
internal class EndToEndApp {
    @Bean
    fun dataSource(): DataSource = h2Source(System.getProperty("e2e.url"))

    @Bean("report")
    fun report(): Job = ReportJob()

    @Bean
    fun everySecond(): JobSpec = jobSpec("every-second", "report") { schedule(Schedule.every(Duration.ofSeconds(1))) }

    @Bean
    fun listener(): TravakoListener = object : TravakoListener {
        override fun onHandlerMissing(jobKey: String, handler: String) {
            missingHandlers += jobKey
        }

        override fun onSucceeded(ctx: JobContext, took: Duration) = Unit
    }
}

/**
 * US1 and US2 on a real `SpringApplication` and a real database (H2): the scheduler runs with the application, stops
 * with it, keeps jobs created at runtime across a restart, and resolves class handlers as the contract says.
 */
internal class SpringBootEndToEndTest {
    private val url = "jdbc:h2:mem:e2e-${UUID.randomUUID()};DB_CLOSE_DELAY=-1"

    private fun start(vararg extra: String): ConfigurableApplicationContext {
        System.setProperty("e2e.url", url)
        return SpringApplicationBuilder(EndToEndApp::class.java).web(WebApplicationType.NONE).properties(
            "arkitik.travako.cluster=e2e",
            "arkitik.travako.runner-id=node-${UUID.randomUUID()}",
            "arkitik.travako.store.exposed.schema-mode=create",
            "arkitik.travako.poll.min-interval=10ms",
            "arkitik.travako.poll.max-interval=50ms",
            "arkitik.travako.shutdown-timeout=5s",
            "spring.lifecycle.timeout-per-shutdown-phase=20s",
            *extra,
        ).run()
    }

    private fun runners(state: String): Int = h2Source(url).connection.use { c ->
        val sql = "SELECT COUNT(*) FROM travako_runner WHERE runner_state = '$state'"
        c.createStatement().use { st -> st.executeQuery(sql).use { it.next(); it.getInt(1) } }
    }

    @Test
    fun `the job bean runs on the schedule of the job-description bean and the node is down after the context stops`() {
        val before = Runs.report.get()
        start().use { ctx ->
            waitUntil(message = "the job ran") { Runs.report.get() > before }
            assertEquals(1, runners("UP"))
            assertNotNull(ctx.getBean(Travako::class.java).get("every-second"))
        }
        assertEquals(0, runners("UP"))
        assertEquals(1, runners("DOWN"))
    }

    @Test
    fun `a job created at runtime is still there and still runs after a restart`() {
        val key = "runtime-${UUID.randomUUID()}"
        start().use { ctx ->
            ctx.getBean(Travako::class.java).schedule(
                jobSpec(key, "report") { schedule(Schedule.once(Instant.now().plus(Duration.ofHours(1)))) },
            )
        }
        start().use { ctx ->
            val travako = ctx.getBean(Travako::class.java)
            assertNotNull(travako.get(key))
            assertEquals(JobStatus.WAITING, travako.get(key)!!.status)
            assertTrue(travako.triggerNow(key))
            waitUntil(message = "the restored job ran") { travako.get(key)?.lastFireAt != null }
        }
    }

    @Test
    fun `a class handler that is a bean runs and one outside the allow-list is handed back and reported`() {
        start().use { ctx ->
            val travako = ctx.getBean(Travako::class.java)
            val now = Schedule.once(Instant.now())
            travako.schedule(JobSpec.forClass("by-bean", ReportJob::class.java).schedule(now).build())
            travako.schedule(JobSpec.forClass("outside", AllowedJob::class.java).schedule(now).build())
            waitUntil(message = "the bean class ran") { travako.get("by-bean")?.lastFireAt != null }
            waitUntil(message = "the missing handler was reported") { "outside" in missingHandlers }
            waitUntil(message = "the job was handed back") { travako.get("outside")?.status == JobStatus.WAITING }
        }
    }

    @Test
    fun `a class outside the beans runs once its package is on the allow-list`() {
        val before = Runs.allowed.get()
        start("arkitik.travako.class-handlers.instantiate-packages=io.arkitik.travako.spring.fixtures").use { ctx ->
            ctx.getBean(Travako::class.java).schedule(
                JobSpec.forClass("allowed", AllowedJob::class.java).schedule(Schedule.once(Instant.now())).build(),
            )
            waitUntil(message = "the allow-listed class ran") { Runs.allowed.get() > before }
        }
        assertTrue(Runs.allowed.get() > before)
    }
}
