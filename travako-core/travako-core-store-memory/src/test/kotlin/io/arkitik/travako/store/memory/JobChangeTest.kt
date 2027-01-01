package io.arkitik.travako.store.memory

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.NewJob
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class JobChangeTest {
    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private val later = now.plusSeconds(60)
    private val hourly = Schedule.every(Duration.ofHours(1))
    private val spec = JobSpec("a", "h", Schedule.every(Duration.ofMinutes(1)))
    private val waiting = JobChange.created(NewJob("c", spec, now), now)
    private val running = waiting.copy(status = JobStatus.RUNNING, version = 1, attempt = 2)

    @Test
    fun `a schedule change makes an idle job due at the new time`() {
        val done = waiting.copy(status = JobStatus.DONE, nextFireAt = null, attempt = 2)
        val changed = spec.copy(schedule = hourly)
        val expected = waiting.copy(spec = changed, nextFireAt = later, version = 1, updatedAt = later)
        assertEquals(expected, JobChange.rescheduled(done, hourly, later, later))
    }

    @Test
    fun `a schedule change of a running job moves its next fire only when the schedule differs`() {
        val changed = running.copy(spec = spec.copy(schedule = hourly), nextFireAt = later, attempt = 0)
        assertEquals(changed, JobChange.rescheduled(running, hourly, later, now))
        assertEquals(running, JobChange.rescheduled(running, spec.schedule, later, now))
    }

    @Test
    fun `a job moved onto the time of its last fire forgets that fire`() {
        val fired = waiting.copy(lastFireAt = later)
        assertNull(JobChange.rescheduled(fired, hourly, later, now).lastFireAt)
    }

    @Test
    fun `a pause waits for the end of a run and changes nothing twice`() {
        assertEquals(running.copy(pauseRequested = true), JobChange.pausedState(running, true))
        assertEquals(waiting.copy(status = JobStatus.PAUSED, version = 1), JobChange.pausedState(waiting, true))
        assertNull(JobChange.pausedState(waiting, false))
        assertNull(JobChange.pausedState(running, false))
    }

    @Test
    fun `switching an idle job drops a pause request left on it`() {
        val stale = waiting.copy(pauseRequested = true)
        assertEquals(false, JobChange.pausedState(stale, true)?.pauseRequested)
        assertEquals(false, JobChange.pausedState(stale.copy(status = JobStatus.PAUSED), false)?.pauseRequested)
    }
}
