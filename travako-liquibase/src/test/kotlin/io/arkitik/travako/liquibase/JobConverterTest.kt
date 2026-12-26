package io.arkitik.travako.liquibase

import java.time.LocalDateTime
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

/** The mapping of data-model.md: identity, handler, state map, due time, limits, defaults. */
internal class JobConverterTest {
    private val converter = JobConverter(AMMAN, RUN_START)
    private val now = RUN_START.toEpochMilli()

    private fun ok(job: V3Job) = assertIs<Converted.Ok>(converter.convert(job))

    private fun skipped(job: V3Job) = assertIs<Converted.Skipped>(converter.convert(job))

    @Test
    fun `identity, handler and defaults of a waiting cron job`() {
        val result = ok(named("nightly").copy(cluster = "billing", params = mapOf("a" to "1")))
        val job = result.job
        assertEquals(UUID.nameUUIDFromBytes("billing/nightly".toByteArray()).toString(), job.id)
        assertEquals("billing", job.cluster)
        assertEquals("nightly", job.key)
        assertEquals("class:com.acme.nightly", job.handler)
        assertEquals("WAITING", job.status)
        assertEquals("""{"a":"1"}""", job.params)
        assertNull(result.change)
        assertEquals(java.time.Instant.parse("2026-12-25T09:00:00Z").toEpochMilli(), job.nextFireAt)
        val values = job.values()
        assertEquals(V4Job.COLUMNS.size, values.size)
        val defaults = listOf(values[9], values[14], values[15], values[16], values[17], values[19])
        assertEquals(listOf(0.toShort(), 0L, 0, 1, 30_000L, "FIRE_NOW"), defaults)
    }

    @Test
    fun `waiting without a due time, and down, are due at the start of the run and down is reported`() {
        assertEquals(now, ok(BASE_JOB.copy(nextRun = null)).job.nextFireAt)
        val down = ok(BASE_JOB.copy(status = "DOWN", nextRun = null))
        assertEquals("WAITING", down.job.status)
        assertEquals(StateChange("DOWN", "WAITING"), down.change)
    }

    @Test
    fun `running becomes waiting and due now, also for a one-time job, and is reported`() {
        val running = ok(BASE_JOB.copy(status = "RUNNING", nextRun = LocalDateTime.of(2026, 12, 20, 1, 0)))
        assertEquals(now, running.job.nextFireAt)
        assertEquals(StateChange("RUNNING", "WAITING"), running.change)
        val once = ok(BASE_JOB.copy(status = "RUNNING", singleRun = true, nextRun = null))
        assertEquals("ONCE", once.job.scheduleType)
        assertEquals(now, once.job.nextFireAt)
    }

    @Test
    fun `done stays done without a due time`() {
        val done = ok(BASE_JOB.copy(status = "DONE", singleRun = true))
        assertEquals("DONE", done.job.status)
        assertNull(done.job.nextFireAt)
        assertNull(done.change)
    }

    @Test
    fun `an unknown status is skipped with the column`() {
        val skipped = skipped(BASE_JOB.copy(status = "PAUSED"))
        assertEquals(SkipReason.UNKNOWN_STATUS, skipped.reason)
        assertEquals("job_status", skipped.field)
    }

    @Test
    fun `a cluster, key or handler over the v4 limit is skipped and a value at the limit is kept`() {
        assertEquals(SkipReason.CLUSTER_TOO_LONG, skipped(BASE_JOB.copy(cluster = "c".repeat(101))).reason)
        ok(BASE_JOB.copy(cluster = "c".repeat(100)))
        assertEquals(SkipReason.KEY_TOO_LONG, skipped(BASE_JOB.copy(key = "k".repeat(191))).reason)
        ok(BASE_JOB.copy(key = "k".repeat(190)).copy(className = "C"))
        val longClass = BASE_JOB.copy(className = "c".repeat(185))
        assertEquals(SkipReason.HANDLER_TOO_LONG, skipped(longClass).reason)
        ok(BASE_JOB.copy(className = "c".repeat(184)))
        val large = BASE_JOB.copy(params = mapOf("k" to "x".repeat(70_000)))
        assertEquals(SkipReason.PARAMS_TOO_LARGE, skipped(large).reason)
    }

    @Test
    fun `cron syntax that the v4 parser does not support is copied and noted`() {
        listOf("0 0 0 L * *", "0 0 0 15W * *", "0 0 0 * * 5#2", "@daily", "0 0 0 1,L * *").forEach {
            val result = ok(BASE_JOB.copy(trigger = it))
            assertEquals(it, result.job.scheduleExpr)
            assertEquals(ConversionNotes.CRON_NOTE, result.note, it)
        }
        listOf("0 0 * * * *", "0 0 12 * JUL WED", "0 */5 * ? * MON-FRI").forEach {
            assertNull(ok(BASE_JOB.copy(trigger = it)).note, it)
        }
    }

    @Test
    fun `a class name of a proxied bean is stored without the proxy suffix`() {
        val cglib = ok(BASE_JOB.copy(className = "com.acme.Report" + "$$" + "SpringCGLIB" + "$$" + "0"))
        assertEquals("class:com.acme.Report", cglib.job.handler)
        assertNull(cglib.note)
        val enhancer = ok(BASE_JOB.copy(className = "com.acme.Report" + "$$" + "EnhancerBySpringCGLIB" + "$$" + "1a2b"))
        assertEquals("class:com.acme.Report", enhancer.job.handler)
    }

    @Test
    fun `the limit for the handler applies to the class name without the proxy suffix`() {
        val name = "c".repeat(184) + "$$" + "SpringCGLIB" + "$$" + "0"
        assertEquals("class:" + "c".repeat(184), ok(BASE_JOB.copy(className = name)).job.handler)
    }

    @Test
    fun `a JDK proxy class cannot be created by a v4 node and is reported`() {
        listOf("jdk.proxy2.\$Proxy12", "com.sun.proxy.\$Proxy7", "\$Proxy3").forEach {
            val result = ok(BASE_JOB.copy(className = it))
            assertEquals(ConversionNotes.PROXY_NOTE, result.note, it)
            assertEquals("class:$it", result.job.handler)
        }
        assertNull(ok(BASE_JOB.copy(className = "com.acme.MyProxy1")).note)
    }

    @Test
    fun `a weekday range that ends in SUN is rewritten and reported, so the job is not left unrunnable`() {
        val result = ok(BASE_JOB.copy(trigger = "0 0 9 * * SAT-SUN"))
        assertEquals("0 0 9 * * 6,7", result.job.scheduleExpr)
        assertEquals(ConversionNotes.WEEKDAY_NOTE, result.note)
    }
}
