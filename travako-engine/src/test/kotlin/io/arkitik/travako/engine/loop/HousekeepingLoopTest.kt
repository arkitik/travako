package io.arkitik.travako.engine.loop

import io.arkitik.travako.JobStatus
import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.NewJob
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.PurgeResult
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class HousekeepingLoopTest {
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
    fun `a store failure is reported`() {
        val failing = object : MaintenanceStore {
            override fun reclaimExpired(cluster: String): Int = error("down")

            override fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant): PurgeResult =
                error("down")
        }
        loop(failing).tick()
        assertEquals(listOf("storeError:purge"), recorder.events)
    }
}
