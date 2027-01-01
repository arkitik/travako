package io.arkitik.travako.store.tck

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.RunnerInfo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/** Job keys, cluster names and runner ids are compared exactly: case, accents and trailing spaces all count. */
abstract class NameContract : StoreContract() {
    @Test
    fun `keys that differ only in case are two jobs`() {
        store.add("order-aB1", clock.instant())
        store.add("order-Ab1", clock.instant(), handler = "x")
        assertEquals("h", store.row("order-aB1").spec.handler)
        assertEquals("x", store.row("order-Ab1").spec.handler)
        store.deleteJob(CLUSTER, "order-aB1")
        assertNull(store.find(CLUSTER, "order-aB1"))
        assertEquals("x", store.row("order-Ab1").spec.handler)
    }

    @Test
    fun `keys that differ only in an accent or a trailing space are two jobs`() {
        val keys = listOf("e", "é", "a", "a ")
        keys.forEachIndexed { index, key -> store.add(key, clock.instant(), handler = "h$index") }
        keys.forEachIndexed { index, key -> assertEquals("h$index", store.row(key).spec.handler, "key '$key'") }
    }

    @Test
    fun `clusters that differ only in case are two clusters`() {
        store.add("a", clock.instant(), cluster = "prod")
        store.add("a", clock.instant(), handler = "x", cluster = "Prod")
        assertEquals("h", store.find("prod", "a")?.spec?.handler)
        assertEquals("x", store.find("Prod", "a")?.spec?.handler)
    }

    @Test
    fun `runners whose ids differ only in case do not hold each other's jobs`() {
        store.registerRunner(RunnerInfo(CLUSTER, "r1", "host", clock.instant(), "test"))
        store.add("a", clock.instant())
        val lease = claimed().single().job.leaseUntil
        store.registerRunner(RunnerInfo(CLUSTER, "R1", "host", clock.instant(), "test"))
        assertEquals(JobStatus.RUNNING, store.row("a").status)
        assertTrue(store.heartbeat(CLUSTER, "R1", clock.instant().plusSeconds(120)))
        assertEquals(lease, store.row("a").leaseUntil)
        assertEquals("r1", store.row("a").owner)
    }
}
