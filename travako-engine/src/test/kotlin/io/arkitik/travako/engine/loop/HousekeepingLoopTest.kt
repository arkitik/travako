package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.captureLogs
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.PurgeResult
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

internal class HousekeepingLoopTest {
    private val kit = StoreKit()
    private val recorder = Recorder()
    private val settings = HousekeepingSettings(
        CLUSTER, Duration.ofHours(1), Duration.ofDays(2), Duration.ofDays(1), Duration.ofMinutes(1),
    )

    private fun loop(maintenance: MaintenanceStore = kit.store) = HousekeepingLoop(
        HousekeepingStores(maintenance, kit.store), kit.store, settings, ListenerDispatcher(listOf(recorder)),
    )

    @Test
    fun `old finished jobs are purged and the interval is returned`() {
        kit.store.complete(kit.claim(), Outcome.Succeeded(null))
        kit.clock.advance(Duration.ofDays(3))
        assertEquals(Duration.ofHours(1), loop().tick())
        assertNull(kit.store.find(CLUSTER, "job"))
    }

    @Test
    fun `a far overdue waiting job is only logged, never touched`() {
        kit.store.upsertJob(NewJob(CLUSTER, spec(), kit.clock.instant()))
        kit.clock.advance(Duration.ofHours(1))
        loop().tick()
        assertEquals(JobStatus.WAITING, kit.store.find(CLUSTER, "job")?.status)
        assertEquals(emptyList(), recorder.events)
    }

    @Test
    fun `an overdue job behind more healthy jobs than the limit is still reported`() {
        kit.store.upsertJob(NewJob(CLUSTER, spec("z"), kit.clock.instant()))
        kit.clock.advance(Duration.ofHours(1))
        repeat(OVERDUE_SCAN_LIMIT + 1) { kit.store.upsertJob(NewJob(CLUSTER, spec("a$it"), kit.clock.instant())) }
        val warned = captureLogs { loop().tick() }.filter { "is unclaimed" in it.formattedMessage }
        assertEquals(listOf<Any?>("z"), warned.map { it.argumentArray.first() })
    }

    @Test
    fun `a store failure is reported`() {
        val failing = object : MaintenanceStore {
            override fun reclaimExpired(cluster: String): Int = error("down")

            override fun purge(
                cluster: String,
                doneBefore: Instant,
                runnersBefore: Instant,
                keepJobs: Set<String>,
            ): PurgeResult = error("down")
        }
        loop(failing).tick()
        assertEquals(listOf("storeError:purge"), recorder.events)
    }

    @Test
    fun `a failing overdue scan is labelled as such and the purge is not blamed`() {
        val failingJobs = object : JobStore by kit.store {
            override fun list(cluster: String, filter: JobFilter): List<JobRecord> = error("scan failed")
        }
        val scanning = HousekeepingLoop(
            HousekeepingStores(kit.store, failingJobs), kit.store, settings, ListenerDispatcher(listOf(recorder)),
        )
        assertEquals(Duration.ofHours(1), scanning.tick())
        assertEquals(listOf("storeError:overdueScan"), recorder.events)
    }

    @Test
    fun `the overdue scan asks for no more jobs than its documented limit`() {
        var asked = 0
        val countingJobs = object : JobStore by kit.store {
            override fun list(cluster: String, filter: JobFilter): List<JobRecord> {
                asked = filter.limit
                return emptyList()
            }
        }
        HousekeepingLoop(
            HousekeepingStores(kit.store, countingJobs), kit.store, settings, ListenerDispatcher(listOf(recorder)),
        ).tick()
        assertEquals(OVERDUE_SCAN_LIMIT, asked)
    }
}
