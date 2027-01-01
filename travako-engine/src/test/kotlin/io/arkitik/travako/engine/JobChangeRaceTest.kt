package io.arkitik.travako.engine

import io.arkitik.travako.Schedule
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.TravakoStore
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Review finding M1: another node changes the job between the read and the write of `reschedule` or `updateParams`. */
internal class JobChangeRaceTest {
    private val kit = StoreKit()
    private val otherNode = nodeOn(kit.store)
    private val everyFiveSeconds = Schedule.every(Duration.ofSeconds(5))
    private val tenant = mapOf("tenant" to "7")

    private fun nodeOn(store: TravakoStore) = JobAdmin(CLUSTER, store, SpecWriter(CLUSTER, store, store))

    /** A node for which [change] happens right after it has read the job for the first time. */
    private fun nodeInterruptedBy(change: () -> Unit): JobAdmin {
        var pending = true
        return nodeOn(object : TravakoStore by kit.store {
            override fun find(cluster: String, key: String): JobRecord? = kit.store.find(cluster, key).also {
                if (pending) {
                    pending = false
                    change()
                }
            }
        })
    }

    @Test
    fun `a job cancelled during a reschedule stays cancelled`() {
        otherNode.schedule(spec("a"))
        nodeInterruptedBy { otherNode.cancel("a") }.reschedule("a", everyFiveSeconds)
        assertNull(otherNode.get("a"), "the cancelled job came back")
    }

    @Test
    fun `params changed during a reschedule are kept`() {
        otherNode.schedule(spec("a"))
        nodeInterruptedBy { otherNode.updateParams("a", tenant) }.reschedule("a", everyFiveSeconds)
        assertEquals(everyFiveSeconds, otherNode.get("a")?.schedule)
        assertEquals(tenant, otherNode.get("a")?.params, "the params change was lost")
    }

    @Test
    fun `a schedule changed during updateParams is kept`() {
        otherNode.schedule(spec("a"))
        nodeInterruptedBy { otherNode.reschedule("a", everyFiveSeconds) }.updateParams("a", tenant)
        assertEquals(tenant, otherNode.get("a")?.params)
        assertEquals(everyFiveSeconds, otherNode.get("a")?.schedule, "the schedule change was lost")
    }
}
