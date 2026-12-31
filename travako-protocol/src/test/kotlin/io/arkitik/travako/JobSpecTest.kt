package io.arkitik.travako

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull
import kotlin.test.assertTrue

internal class JobSpecTest {
    private val every = Schedule.every(Duration.ofMinutes(1))

    private val base = JobSpec("k", "h", every)

    private fun assertInvalid(field: String, block: () -> Unit) {
        val error = assertFailsWith<InvalidJobSpec> { block() }
        assertTrue(error.message!!.contains(field), error.message)
    }

    @Test
    fun `defaults follow the data model`() {
        val spec = JobSpec.builder("k", "h").schedule(every).build()
        assertEquals(emptyMap(), spec.params)
        assertEquals(JobSpec.Misfire.FireNow, spec.misfire)
        assertEquals(1, spec.maxAttempts)
        assertEquals(Duration.ofSeconds(30), spec.backoff)
        assertNull(spec.timeout)
    }

    @Test
    fun `key and handler must be text of at most 190 characters`() {
        assertInvalid("key") { base.copy(key = "") }
        assertInvalid("key") { base.copy(key = "  ") }
        assertInvalid("key") { base.copy(key = "k".repeat(191)) }
        assertInvalid("handler") { base.copy(handler = " ") }
        assertInvalid("handler") { base.copy(handler = "h".repeat(191)) }
        assertEquals(190, base.copy(key = "k".repeat(190)).key.length)
    }

    @Test
    fun `params keys must not be blank`() {
        assertInvalid("params") { base.copy(params = mapOf(" " to "v")) }
        assertEquals("v", base.copy(params = mapOf("a" to "v")).params["a"])
    }

    @Test
    fun `max attempts is at least one`() {
        assertInvalid("maxAttempts") { base.copy(maxAttempts = 0) }
        assertEquals(3, base.copy(maxAttempts = 3).maxAttempts)
    }

    @Test
    fun `backoff is not negative`() {
        assertInvalid("backoff") { base.copy(backoff = Duration.ofSeconds(-1)) }
        assertEquals(Duration.ZERO, base.copy(backoff = Duration.ZERO).backoff)
    }

    @Test
    fun `timeout is null or positive`() {
        assertInvalid("timeout") { base.copy(timeout = Duration.ZERO) }
        assertInvalid("timeout") { base.copy(timeout = Duration.ofSeconds(-1)) }
        assertEquals(Duration.ofSeconds(5), base.copy(timeout = Duration.ofSeconds(5)).timeout)
    }

    @Test
    fun `builder requires key and handler at creation and schedule at build`() {
        assertInvalid("key") { JobSpec.builder("", "h") }
        assertInvalid("handler") { JobSpec.builder("k", "") }
        assertInvalid("schedule") { JobSpec.builder("k", "h").build() }
    }

    @Test
    fun `builder carries every field`() {
        val spec = JobSpec.builder("k", "h").schedule(every).params("a" to "1").param("b", "2")
            .misfire(JobSpec.Misfire.Skip).maxAttempts(4).backoff(Duration.ofSeconds(2))
            .timeout(Duration.ofSeconds(9)).build()
        assertEquals(mapOf("a" to "1", "b" to "2"), spec.params)
        assertEquals(JobSpec.Misfire.Skip, spec.misfire)
        assertEquals(4, spec.maxAttempts)
        assertEquals(Duration.ofSeconds(9), spec.timeout)
    }

    @Test
    fun `dsl builds the same spec as the builder`() {
        val viaDsl = jobSpec("k", "h") { schedule(every) }
        assertEquals(JobSpec.builder("k", "h").schedule(every).build(), viaDsl)
    }

    @Test
    fun `class handler uses the class name prefix`() {
        class Sample : Job {
            override fun run(ctx: JobContext) = Unit
        }
        val expected = "class:" + Sample::class.java.name
        assertEquals(expected, JobSpec.forClass("k", Sample::class.java).schedule(every).build().handler)
        assertEquals(expected, jobSpec<Sample>("k") { schedule(every) }.handler)
    }

    @Test
    fun `job filter limit is positive and defaults to 1000`() {
        assertEquals(1000, JobFilter().limit)
        assertFailsWith<IllegalArgumentException> { JobFilter(limit = 0) }
    }

    @Test
    fun `timeout and backoff must be whole milliseconds, since that is how they are stored`() {
        val every = Schedule.every(Duration.ofSeconds(1))
        listOf(Duration.ofNanos(500_000), Duration.ofNanos(1_500_000)).forEach {
            assertFailsWith<InvalidJobSpec> { JobSpec("k", "h", every, timeout = it) }
            assertFailsWith<InvalidJobSpec> { JobSpec("k", "h", every, backoff = it) }
        }
        JobSpec("k", "h", every, backoff = Duration.ZERO, timeout = Duration.ofMillis(1))
    }
}
