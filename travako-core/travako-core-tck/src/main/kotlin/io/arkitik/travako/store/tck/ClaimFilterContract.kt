package io.arkitik.travako.store.tck

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** Which jobs a node may claim: exact handlers, handler prefixes and excluded handlers (rule 2). */
abstract class ClaimFilterContract : StoreContract() {
    private fun claimedKeys(
        handlers: Set<String>,
        prefixes: Set<String> = emptySet(),
        exclude: Set<String> = emptySet(),
    ) =
        store.claimDue(BASE_REQUEST.copy(handlers = handlers, handlerPrefixes = prefixes, excludeHandlers = exclude))
            .claims.map { it.job.spec.key }.sorted()

    @Test
    fun `only exact handler names are claimed`() {
        store.add("a", clock.instant(), handler = "h")
        store.add("b", clock.instant(), handler = "other")
        assertEquals(listOf("a"), claimedKeys(setOf("h")))
    }

    @Test
    fun `a handler prefix claims every handler that starts with it`() {
        store.add("a", clock.instant(), handler = "class:com.acme.A")
        store.add("b", clock.instant(), handler = "class:com.acme.B")
        store.add("c", clock.instant(), handler = "named")
        assertEquals(listOf("a", "b"), claimedKeys(emptySet(), setOf("class:")))
    }

    @Test
    fun `excluded handlers are not claimed even when they match`() {
        store.add("a", clock.instant(), handler = "class:com.acme.A")
        store.add("b", clock.instant(), handler = "class:com.acme.B")
        assertEquals(listOf("b"), claimedKeys(emptySet(), setOf("class:"), setOf("class:com.acme.A")))
    }

    @Test
    fun `the next wake time only considers jobs the node could claim`() {
        val soon = clock.instant().plusSeconds(10)
        store.add("mine", clock.instant().plusSeconds(60))
        store.add("theirs", soon, handler = "other")
        assertEquals(clock.instant().plusSeconds(60), store.claimDue(BASE_REQUEST).nextWakeAt)
    }

    @Test
    fun `a node with no handlers claims nothing`() {
        store.add("a", clock.instant())
        assertEquals(emptyList<String>(), claimedKeys(emptySet()))
    }
}
