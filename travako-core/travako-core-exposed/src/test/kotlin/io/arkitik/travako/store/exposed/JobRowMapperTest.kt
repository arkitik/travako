package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.SchemaUtils
import org.jetbrains.exposed.v1.jdbc.insert
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

internal class JobRowMapperTest {
    private val db = Database.connect("jdbc:h2:mem:mapper${System.nanoTime()};DB_CLOSE_DELAY=-1", "org.h2.Driver")
    private val jobs = JobTable("")
    private val mapper = JobRowMapper(jobs)
    private val at = Instant.parse("2026-03-04T05:06:07Z")

    private fun insertJob(spec: JobSpec) = transaction(db) {
        SchemaUtils.create(jobs)
        jobs.insert {
            it[id] = "1"
            it[cluster] = "c"
            it[jobKey] = spec.key
            mapper.fill(it, spec)
            it[status] = "WAITING"
            it[pauseRequested] = 1
            it[nextFireAt] = at
            it[version] = 4
            it[attempt] = 2
            it[createdAt] = at
            it[updatedAt] = at
        }
    }

    private fun load(): JobRecord = transaction(db) { mapper.record(jobs.selectAll().single()) }

    @Test
    fun `a stored job reads back as the record that was written`() {
        val spec = JobSpec(
            "k", "h", Schedule.Cron("0 0 * * * *"), mapOf("a" to "b"), JobSpec.Misfire.Skip, 3,
            Duration.ofSeconds(9), Duration.ofMinutes(2),
        )
        insertJob(spec)
        val record = load()
        assertEquals(spec, record.spec)
        assertEquals(JobStatus.WAITING, record.status)
        assertEquals(true, record.pauseRequested)
        assertEquals(at, record.nextFireAt)
        assertEquals(4L to 2, record.version to record.attempt)
        assertNull(record.owner)
    }

    @Test
    fun `a damaged schedule names the job and does not stop the others`() {
        insertJob(JobSpec("k", "h", Schedule.Once(at)))
        transaction(db) { jobs.update({ jobs.id eq "1" }) { it[scheduleExpr] = "garbage" } }
        val error = assertFailsWith<StoreFailure> { load() }
        assertEquals(true, error.message!!.contains("c/k"))
        assertNull(transaction(db) { mapper.recordOrNull(jobs.selectAll().single()) })
    }

    @Test
    fun `damaged params are a failure for that job`() {
        insertJob(JobSpec("k", "h", Schedule.Once(at)))
        transaction(db) { jobs.update({ jobs.id eq "1" }) { it[params] = "{broken" } }
        assertFailsWith<StoreFailure> { load() }
    }
}
