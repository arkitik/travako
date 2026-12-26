package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals

internal class ClaimQueryTest {
    private val db = TestDatabase()
    private val store = db.store()

    private fun claimedKeys(request: io.arkitik.travako.store.ClaimRequest) =
        store.claimDue(request).claims.map { it.job.spec.key }.sorted()

    @Test
    fun `a prefix matches literally, percent and underscore are not wildcards`() {
        listOf("a_x", "abx", "a%x", "azzz").forEach { store.upsertJob(db.job(it, handler = it)) }
        assertEquals(listOf("a_x"), claimedKeys(db.request(handlers = emptySet(), prefixes = setOf("a_"))))
        assertEquals(listOf("a%x"), claimedKeys(db.request(handlers = emptySet(), prefixes = setOf("a%"))))
    }

    @Test
    fun `exact names and prefixes combine and excluded names win`() {
        listOf("x1", "x2", "y1", "z1").forEach { store.upsertJob(db.job(it, handler = it)) }
        val request = db.request(handlers = setOf("y1"), prefixes = setOf("x")).copy(excludeHandlers = setOf("x2"))
        assertEquals(listOf("x1", "y1"), claimedKeys(request))
    }

    @Test
    fun `a request without handlers or prefixes claims nothing`() {
        store.upsertJob(db.job("a"))
        assertEquals(emptyList(), claimedKeys(db.request(handlers = emptySet())))
    }

    @Test
    fun `the limit applies and the next wake is the first job left over`() {
        (1..3).forEach { store.upsertJob(db.job("j$it", at = db.clock.instant().minusSeconds(10L - it))) }
        val result = store.claimDue(db.request(limit = 2))
        assertEquals(2, result.claims.size)
        assertEquals(db.clock.instant().minusSeconds(7), result.nextWakeAt)
    }
}
