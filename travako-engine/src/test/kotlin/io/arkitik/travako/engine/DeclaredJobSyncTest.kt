package io.arkitik.travako.engine

import io.arkitik.travako.JobSpec
import io.arkitik.travako.JobStatus
import io.arkitik.travako.Schedule
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.Outcome
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** What a restart does to jobs that are already in the store (design 8, code-declared jobs). */
internal class DeclaredJobSyncTest {
    private val kit = StoreKit()
    private val writer = SpecWriter(CLUSTER, kit.store, kit.store)
    private val admin = JobAdmin(CLUSTER, kit.store, writer)
    private val daily = JobSpec("daily", "h", Schedule.afterEach(Duration.ofHours(24)))

    private fun sync(vararg specs: JobSpec, mode: SyncMode = SyncMode.DECLARED_WINS) =
        DeclaredJobSync(writer, specs.toList(), mode).sync()

    @Test
    fun `a finished once job is not brought back by a restart`() {
        val once = JobSpec("once", "h", Schedule.once(kit.clock.instant()))
        sync(once)
        kit.store.complete(kit.claim(once), Outcome.Succeeded(null))
        sync(once)
        assertEquals(JobStatus.DONE, kit.store.find(CLUSTER, "once")?.status)
    }

    @Test
    fun `a restart does not push the next fire of a recurring job`() {
        sync(daily)
        val next = kit.store.find(CLUSTER, "daily")!!.nextFireAt
        kit.clock.advance(Duration.ofHours(5))
        sync(daily)
        assertEquals(next, kit.store.find(CLUSTER, "daily")?.nextFireAt)
    }

    @Test
    fun `params set through the api survive when the declaration has none`() {
        sync(daily)
        admin.updateParams("daily", mapOf("tenant" to "7"))
        sync(daily)
        assertEquals(mapOf("tenant" to "7"), kit.store.find(CLUSTER, "daily")?.spec?.params)
    }

    /** Syncs [declared] while the api changes the params between the sync's read of the row and its write. */
    private fun syncWhileParamsChange(declared: JobSpec, params: Map<String, String>) {
        var pending = true
        val racing = object : JobStore by kit.store {
            override fun find(cluster: String, key: String) = kit.store.find(cluster, key).also {
                if (pending) {
                    pending = false
                    admin.updateParams(key, params)
                }
            }
        }
        DeclaredJobSync(SpecWriter(CLUSTER, racing, kit.store), listOf(declared), SyncMode.DECLARED_WINS).sync()
    }

    @Test
    fun `params changed through the api while the sync runs are not overwritten`() {
        sync(daily)
        syncWhileParamsChange(daily.copy(handler = "other"), mapOf("tenant" to "7"))
        assertEquals(mapOf("tenant" to "7"), kit.store.find(CLUSTER, "daily")?.spec?.params)
        syncWhileParamsChange(daily.copy(schedule = Schedule.afterEach(Duration.ofHours(1))), mapOf("tenant" to "8"))
        assertEquals(mapOf("tenant" to "8"), kit.store.find(CLUSTER, "daily")?.spec?.params)
    }

    @Test
    fun `declared params replace the stored ones`() {
        sync(daily)
        admin.updateParams("daily", mapOf("tenant" to "7"))
        sync(daily.copy(params = mapOf("tenant" to "9")))
        assertEquals(mapOf("tenant" to "9"), kit.store.find(CLUSTER, "daily")?.spec?.params)
    }

    @Test
    fun `a changed handler is applied and the fire time kept`() {
        sync(daily)
        val next = kit.store.find(CLUSTER, "daily")!!.nextFireAt
        sync(daily.copy(handler = "other"))
        val row = kit.store.find(CLUSTER, "daily")!!
        assertEquals("other", row.spec.handler)
        assertEquals(next, row.nextFireAt)
    }

    @Test
    fun `a changed schedule gets a new first fire and a paused job stays paused`() {
        sync(daily)
        admin.pause("daily")
        sync(daily.copy(schedule = Schedule.FixedDelay(Duration.ofHours(1), Duration.ofMinutes(5))))
        val row = kit.store.find(CLUSTER, "daily")!!
        assertEquals(JobStatus.PAUSED, row.status)
        assertEquals(kit.clock.instant().plus(Duration.ofMinutes(5)), row.nextFireAt)
    }

    @Test
    fun `create only leaves an existing job alone`() {
        sync(daily)
        sync(daily.copy(handler = "other"), mode = SyncMode.CREATE_ONLY)
        assertEquals("h", kit.store.find(CLUSTER, "daily")?.spec?.handler)
    }

    @Test
    fun `a running node never purges its declared once jobs`() {
        val store = InMemoryStore()
        val declared = JobSpec("declared", "h", Schedule.once(Instant.now()))
        val node = TravakoEngine.builder().cluster(CLUSTER).store(store).job(declared).handler("h") { }
            .config {
                pollMinInterval = Duration.ofMillis(10)
                pollMaxInterval = Duration.ofMillis(20)
                housekeepingInterval = Duration.ofMillis(20)
                retainDone = Duration.ZERO
            }
            .build()
        node.use {
            it.start()
            it.schedule(JobSpec("dynamic", "h", Schedule.once(Instant.now())))
            val end = System.nanoTime() + Duration.ofSeconds(5).toNanos()
            while (it.get("dynamic") != null && System.nanoTime() < end) Thread.sleep(10)
            assertNull(it.get("dynamic"), "the purge did not run")
            assertEquals(JobStatus.DONE, it.get("declared")?.status)
        }
    }
}
