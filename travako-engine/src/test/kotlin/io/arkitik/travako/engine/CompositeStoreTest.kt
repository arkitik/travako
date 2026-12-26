package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.JobContext
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.TravakoStore
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

// One small class per role, as a third party would write them; each forwards to a backing store.
private class Clocks(backing: StoreClock) : StoreClock by backing
private class Runners(backing: RunnerStore) : RunnerStore by backing
private class Maintenance(backing: MaintenanceStore) : MaintenanceStore by backing
private class Jobs(backing: JobStore) : JobStore by backing
private class Claims(backing: ClaimStore) : ClaimStore by backing

// Suppressed on purpose: one constructor parameter per store role is the point of the composition.
/** A store assembled from the five role classes with Kotlin delegation. */
@Suppress("LongParameterList")
private class ComposedStore(
    clock: Clocks, runners: Runners, maintenance: Maintenance, jobs: Jobs, claims: Claims,
) : TravakoStore,
    StoreClock by clock,
    RunnerStore by runners,
    MaintenanceStore by maintenance,
    JobStore by jobs,
    ClaimStore by claims

/** User Story 6, scenario 3: a store built from per-role classes runs the engine. */
internal class CompositeStoreTest {
    private val runs = CopyOnWriteArrayList<JobContext>()

    private fun composed(): TravakoStore {
        val backing = InMemoryStore()
        return ComposedStore(Clocks(backing), Runners(backing), Maintenance(backing), Jobs(backing), Claims(backing))
    }

    @Test
    fun `the engine runs a job on a store assembled from role classes`() {
        val store = composed()
        val travako = TravakoEngine.builder().cluster("c").store(store).runnerId("n1").workers(1)
            .config { pollMinInterval = Duration.ofMillis(10); pollMaxInterval = Duration.ofMillis(50) }
            .handler("work", Job { runs += it })
            .build()
        travako.use {
            it.start()
            it.schedule(jobSpec("once", "work") { schedule(Schedule.once(Instant.now())) })
            val end = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            while (runs.isEmpty() && System.nanoTime() < end) Thread.sleep(10)
            assertEquals(1, runs.size)
            assertTrue(runs.single().runnerId == "n1")
            while (it.get("once")?.status != JobStatus.DONE && System.nanoTime() < end) Thread.sleep(10)
            assertEquals(JobStatus.DONE, it.get("once")?.status)
        }
    }
}
