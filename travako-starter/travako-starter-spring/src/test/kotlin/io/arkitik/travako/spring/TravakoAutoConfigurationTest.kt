package io.arkitik.travako.spring

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobSpec
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.spring.fixtures.CleanupJob
import io.arkitik.travako.spring.fixtures.ReportJob
import io.arkitik.travako.spring.fixtures.Runs
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.memory.InMemoryStore
import io.arkitik.travako.jobSpec
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.SmartLifecycle
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.function.Supplier
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** US1 and US2 with the real engine on the in-memory store: bean discovery, sync modes, failures, the facade. */
internal class TravakoAutoConfigurationTest {
    private val hourly = Schedule.every(Duration.ofHours(1))

    private fun spec(key: String = "nightly", handler: String = "report", every: Schedule = hourly) =
        JobSpec(key, handler, every, mapOf("origin" to "bean"))

    @Test
    fun `one setting and one store give a started scheduler with the job beans as handlers`() {
        memoryRunner().withBean("report", ReportJob::class.java).run { ctx ->
            assertNull(ctx.startupFailure)
            val travako = ctx.getBean(Travako::class.java)
            assertEquals(setOf("report", "class:" + ReportJob::class.java.name), travako.handlers())
            assertFailsWith<IllegalStateException>("started by the lifecycle") { travako.start() }
        }
    }

    @Test
    fun `a missing cluster fails the start with a message that names the setting`() {
        memoryRunner().withPropertyValues("arkitik.travako.cluster=").run { ctx ->
            val failure = causeOf<InvalidConfigurationPropertyValueException>(ctx.startupFailure)
            assertNotNull(failure, messages(ctx.startupFailure))
            assertEquals("arkitik.travako.cluster", failure.name)
        }
    }

    @Test
    fun `a lease shorter than three heartbeats fails the start and explains the rule`() {
        memoryRunner().withPropertyValues("arkitik.travako.lease=20s").run { ctx ->
            val failure = causeOf<InvalidConfigurationPropertyValueException>(ctx.startupFailure)
            assertNotNull(failure, messages(ctx.startupFailure))
            assertEquals("arkitik.travako.lease", failure.name)
            assertTrue(failure.reason.orEmpty().contains("heartbeat"))
        }
    }

    @Test
    fun `job spec beans are created as jobs at start in declared-wins mode and update an existing one`() {
        val store = InMemoryStore()
        val old = Schedule.every(Duration.ofMinutes(5))
        store.upsertJob(NewJob("test", JobSpec("nightly", "report", old), Instant.now()))
        memoryRunner(store).withBean(JobSpec::class.java, Supplier { spec() }).run { ctx ->
            val view = ctx.getBean(Travako::class.java).get("nightly")
            assertNotNull(view)
            assertEquals(hourly, view.schedule)
        }
    }

    @Test
    fun `create-only never touches an existing job and off creates nothing`() {
        val store = InMemoryStore()
        val old = Schedule.every(Duration.ofMinutes(5))
        store.upsertJob(NewJob("test", JobSpec("nightly", "report", old), Instant.now()))
        memoryRunner(store).withPropertyValues("arkitik.travako.sync=create-only")
            .withBean(JobSpec::class.java, Supplier { spec() })
            .withBean("other", JobSpec::class.java, Supplier { spec("other") }).run { ctx ->
                val travako = ctx.getBean(Travako::class.java)
                assertEquals(old, travako.get("nightly")!!.schedule)
                assertNotNull(travako.get("other"))
            }
        memoryRunner().withPropertyValues("arkitik.travako.sync=off")
            .withBean(JobSpec::class.java, Supplier { spec() }).run { ctx ->
                assertNull(ctx.getBean(Travako::class.java).get("nightly"))
            }
    }

    @Test
    fun `a job spec whose handler no bean provides is created and the application starts`() {
        memoryRunner().withBean(JobSpec::class.java, Supplier { spec("ghost", "no-such-handler") }).run { ctx ->
            assertNull(ctx.startupFailure)
            val travako = ctx.getBean(Travako::class.java)
            assertNotNull(travako.get("ghost"))
            assertTrue("no-such-handler" !in travako.handlers())
        }
    }

    @Test
    fun `a job bean can inject the facade and application listeners receive the events`() {
        val events = CopyOnWriteArrayList<String>()
        val listener = object : TravakoListener {
            override fun onSucceeded(ctx: JobContext, took: Duration) {
                events += ctx.jobKey
            }
        }
        val now = Supplier { jobSpec("now", "uses-facade") { schedule(Schedule.once(Instant.now())) } }
        memoryRunner().withBean("uses-facade", UsesFacade::class.java)
            .withBean(TravakoListener::class.java, Supplier { listener })
            .withBean(JobSpec::class.java, now).run { ctx ->
                assertNull(ctx.startupFailure)
                waitUntil(message = "the job ran") { "now" in events }
            }
    }

    @Test
    fun `closing the context closes the engine gracefully`() {
        var travako: Travako? = null
        memoryRunner().run { ctx -> travako = ctx.getBean(Travako::class.java) }
        assertFailsWith<IllegalStateException> { travako!!.start() }
    }

    @Test
    fun `a stopped context can be started again, with the handlers and the jobs it had`() {
        memoryRunner().withBean("report", ReportJob::class.java).run { ctx ->
            val travako = ctx.getBean(Travako::class.java)
            travako.schedule(spec("kept", every = Schedule.every(Duration.ofHours(1))))
            val source = ctx.sourceApplicationContext as ConfigurableApplicationContext
            source.stop()
            assertFalse(ctx.getBean("travakoLifecycle", SmartLifecycle::class.java).isRunning)
            assertFailsWith<IllegalStateException>("the stopped engine is closed") { travako.start() }
            source.start()
            assertTrue(ctx.getBean("travakoLifecycle", SmartLifecycle::class.java).isRunning)
            assertEquals(setOf("report", "class:" + ReportJob::class.java.name), travako.handlers())
            assertNotNull(travako.get("kept"))
            val before = Runs.report.get()
            travako.schedule(jobSpec("again", "report") { schedule(Schedule.once(Instant.now())) })
            waitUntil(message = "a job runs after the restart") { Runs.report.get() > before }
        }
    }

    @Test
    fun `stop and start can be repeated`() {
        memoryRunner().withBean("report", ReportJob::class.java).run { ctx ->
            val source = ctx.sourceApplicationContext as ConfigurableApplicationContext
            repeat(3) {
                source.stop()
                source.start()
            }
            val handlers = ctx.getBean(Travako::class.java).handlers()
            assertEquals(setOf("report", "class:" + ReportJob::class.java.name), handlers)
        }
    }

    @Test
    fun `two beans of one job class fail the start and name both`() {
        memoryRunner().withBean("one", CleanupJob::class.java).withBean("two", CleanupJob::class.java).run { ctx ->
            assertTrue(messages(ctx.startupFailure).contains("'one'"), messages(ctx.startupFailure))
            assertTrue(messages(ctx.startupFailure).contains("'two'"), messages(ctx.startupFailure))
        }
    }
}

/** A job bean that needs the facade directly; no cycle, since handlers are registered at start. */
internal class UsesFacade(@Suppress("unused") private val travako: Travako) : Job {
    override fun run(ctx: JobContext) = Unit
}
