package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.NextFire
import io.arkitik.travako.store.Outcome
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class CompletionUpdateTest {
    private val now = Instant.parse("2026-01-01T00:00:10Z")
    private val fire = Instant.parse("2026-01-01T00:00:00Z")
    private val later = NextFire(Instant.parse("2026-01-01T01:00:00Z"))
    private val running = JobRecord(
        "c", JobSpec("k", "h", Schedule.Once(fire)), JobStatus.RUNNING, false, fire, null, "r1", now, 3, 1, "old", fire,
        fire,
    )
    private val claim = Claim(running, fire, 3)

    private fun complete(outcome: Outcome, job: JobRecord = running) = CompletionUpdate.apply(job, claim, outcome, now)

    @Test
    fun `success with a next fire waits again and forgets the error and attempts`() {
        val row = complete(Outcome.Succeeded(later))
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(later.at, row.nextFireAt)
        assertEquals(0, row.attempt)
        assertNull(row.lastError)
        assertEquals(fire, row.lastFireAt)
        assertNull(row.owner)
        assertNull(row.leaseUntil)
    }

    @Test
    fun `success without a next fire is done`() {
        val row = complete(Outcome.Succeeded(null))
        assertEquals(JobStatus.DONE, row.status)
        assertNull(row.nextFireAt)
    }

    @Test
    fun `a failure with retry counts the attempt and keeps the error`() {
        val row = complete(Outcome.Failed(later, retry = true, error = "boom"))
        assertEquals(JobStatus.WAITING to 2, row.status to row.attempt)
        assertEquals("boom", row.lastError)
    }

    @Test
    fun `a failure without retry moves on and resets the attempts, without a next fire it fails`() {
        assertEquals(0, complete(Outcome.Failed(later, retry = false, error = "x")).attempt)
        val failed = complete(Outcome.Failed(null, retry = false, error = "x"))
        assertEquals(JobStatus.FAILED, failed.status)
        assertNull(failed.nextFireAt)
    }

    @Test
    fun `a skip finishes like a success but keeps the last fire time`() {
        val row = complete(Outcome.Skipped(later))
        assertEquals(JobStatus.WAITING, row.status)
        assertNull(row.lastFireAt)
    }

    @Test
    fun `released hands the job back unchanged`() {
        val row = complete(Outcome.Released)
        assertEquals(JobStatus.WAITING, row.status)
        assertEquals(1, row.attempt)
        assertEquals("old", row.lastError)
    }

    @Test
    fun `a pause requested while running pauses the waiting result and is cleared`() {
        val row = complete(Outcome.Succeeded(later), running.copy(pauseRequested = true))
        assertEquals(JobStatus.PAUSED to false, row.status to row.pauseRequested)
    }

    @Test
    fun `a NUL is removed from the error text, since PostgreSQL cannot store it`() {
        assertEquals("ab", complete(Outcome.Failed(later, retry = false, error = "a\u0000b")).lastError)
    }

    @Test
    fun `a long error text is trimmed to the column size`() {
        val row = complete(Outcome.Failed(later, retry = false, error = "e".repeat(ERROR_LENGTH + 50)))
        assertEquals(ERROR_LENGTH, row.lastError?.length)
    }
}
