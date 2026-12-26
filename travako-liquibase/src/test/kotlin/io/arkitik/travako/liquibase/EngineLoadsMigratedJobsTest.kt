package io.arkitik.travako.liquibase

import io.arkitik.travako.Job
import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.store.exposed.ExposedStore
import io.arkitik.travako.store.exposed.ExposedStoreConfig
import io.arkitik.travako.store.exposed.SchemaMode
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZoneId
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Design 15 (last paragraph) and SC-001: a migrated database is opened with the v4 store (schema-mode `validate`
 * proves the tables match) and the v4 engine, the schedules and params survive, and a migrated job runs.
 */
internal class EngineLoadsMigratedJobsTest {
    private val db = H2Target.fresh()

    @AfterTest
    fun cleanUp() = db.close()

    private fun migrate() {
        V3Schema.create(db.connection(), "h2")
        val once = V3Row("once", type = "DURATION", trigger = "1000ms", single = true, status = "RUNNING", next = null)
        val rows = listOf(
            V3Row("nightly", params = mapOf("a" to "1", "empty" to "")),
            V3Row("rate", type = "DURATION", trigger = "3600000ms"),
            once,
        )
        V3Schema.insert(db.connection(), rows)
        db.update(mapOf("travako.zone" to "Asia/Amman"))
    }

    private fun assertSchedulesAndParams(engine: Travako) {
        val schedules = engine.list().associate { it.key to it.schedule }
        assertEquals(Schedule.Cron("0 0 * * * *", ZoneId.of("Asia/Amman")), schedules["nightly"])
        assertEquals(Schedule.FixedDelay(Duration.ofHours(1)), schedules["rate"])
        assertEquals(mapOf("a" to "1", "empty" to ""), engine.get("nightly")?.params)
    }

    @Test
    fun `the engine loads the migrated jobs, keeps their schedules and params, and runs a one-time job`() {
        migrate()
        val store = ExposedStore(checkNotNull(db.dataSource), ExposedStoreConfig(schemaMode = SchemaMode.VALIDATE))
        val ran = CountDownLatch(1)
        val job = Job { ran.countDown() }
        TravakoEngine.builder().cluster("main").store(store).handler("class:com.acme.Job", job).build().use { engine ->
            assertSchedulesAndParams(engine)
            engine.start()
            assertTrue(ran.await(15, TimeUnit.SECONDS), "the migrated one-time job did not run")
            assertEquals(JobStatus.DONE, awaitStatus { engine.get("once")?.status })
        }
    }

    @Test
    fun `a migrated weekday range that ends in SUN is loaded by the engine and its next fire is on a weekend day`() {
        V3Schema.create(db.connection(), "h2")
        V3Schema.insert(db.connection(), listOf(V3Row("weekend", trigger = "0 0 9 * * SAT-SUN", next = null)))
        db.update(mapOf("travako.zone" to "Asia/Amman"))
        val store = ExposedStore(checkNotNull(db.dataSource), ExposedStoreConfig(schemaMode = SchemaMode.VALIDATE))
        TravakoEngine.builder().cluster("main").store(store).build().use { engine ->
            val schedule = checkNotNull(engine.get("weekend")).schedule
            assertEquals(Schedule.Cron("0 0 9 * * 6,7", ZoneId.of("Asia/Amman")), schedule)
            val probe = engine.schedule(JobSpec.builder("probe", "class:com.acme.Job").schedule(schedule).build())
            val day = checkNotNull(probe.nextFireAt).atZone(ZoneId.of("Asia/Amman")).dayOfWeek
            assertTrue(day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY, "the next fire is on $day")
        }
    }

    private fun awaitStatus(read: () -> JobStatus?): JobStatus? {
        val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
        while (read() != JobStatus.DONE && System.nanoTime() < end) Thread.sleep(50)
        return read()
    }
}
