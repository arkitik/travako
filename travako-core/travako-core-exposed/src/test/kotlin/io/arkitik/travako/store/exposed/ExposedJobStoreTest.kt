package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobFilter
import io.arkitik.travako.JobStatus
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ExposedJobStoreTest {
    private val db = TestDatabase()
    private val store = db.store()

    @Test
    fun `list filters by status and handler, orders by key and applies the limit`() {
        listOf("c", "a", "b").forEach { store.upsertJob(db.job(it, handler = if (it == "b") "other" else "h")) }
        store.setPaused("c", "c", true)
        assertEquals(listOf("a", "b", "c"), store.list("c", JobFilter()).map { it.spec.key })
        assertEquals(listOf("c"), store.list("c", JobFilter(status = setOf(JobStatus.PAUSED))).map { it.spec.key })
        assertEquals(listOf("b"), store.list("c", JobFilter(handler = "other")).map { it.spec.key })
        assertEquals(listOf("a"), store.list("c", JobFilter(limit = 1)).map { it.spec.key })
    }

    @Test
    fun `jobs of another cluster are not seen`() {
        store.upsertJob(db.job("a"))
        assertEquals(emptyList(), store.list("other", JobFilter()))
        assertEquals(false, store.deleteJob("other", "a"))
    }
}
