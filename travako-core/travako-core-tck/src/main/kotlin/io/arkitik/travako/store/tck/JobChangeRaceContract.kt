package io.arkitik.travako.store.tck

import io.arkitik.travako.Schedule
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Duration
import java.util.concurrent.CyclicBarrier
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

private const val ROUNDS = 1000

/** Two callers change one job at once: no change is lost and a cancelled job stays cancelled (rule 16). */
abstract class JobChangeRaceContract : StoreContract() {
    private val hourly = Schedule.every(Duration.ofHours(1))
    private val tenant = mapOf("tenant" to "7")
    private val pool = Executors.newFixedThreadPool(2)

    @AfterEach
    fun stopCallers() {
        pool.shutdownNow()
    }

    private fun together(first: () -> Unit, second: () -> Unit) {
        val start = CyclicBarrier(2)
        listOf(first, second).map { call ->
            pool.submit {
                start.await()
                call()
            }
        }.forEach { it.get(1, TimeUnit.MINUTES) }
    }

    private fun reschedule(key: String) = store.updateSchedule(CLUSTER, key, hourly, clock.instant())

    @Test
    fun `a job deleted while it is changed stays deleted`() {
        repeat(ROUNDS) { round ->
            store.add("a", clock.instant())
            val change = { if (round % 2 == 0) reschedule("a") else store.updateParams(CLUSTER, "a", tenant) }
            together({ change() }, { store.deleteJob(CLUSTER, "a") })
            assertNull(store.find(CLUSTER, "a"), "round $round")
        }
    }

    @Test
    fun `a schedule change and a params change at the same time are both stored`() {
        repeat(ROUNDS) { round ->
            store.add("j$round", clock.instant())
            together({ reschedule("j$round") }, { store.updateParams(CLUSTER, "j$round", tenant) })
            assertEquals(hourly to tenant, store.row("j$round").spec.let { it.schedule to it.params }, "round $round")
        }
    }
}
