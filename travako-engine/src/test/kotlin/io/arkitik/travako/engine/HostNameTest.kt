package io.arkitik.travako.engine

import io.arkitik.travako.DuplicateRunnerId
import io.arkitik.travako.store.memory.InMemoryStore
import java.net.UnknownHostException
import java.time.Clock
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

internal class HostNameTest {
    private val store = InMemoryStore()
    private val settings = EngineSettings(
        "c", "fixed", store, emptyMap(), emptyList(), null, emptyList(), 1, EngineConfig(), Clock.systemUTC(),
    )

    private fun node(lookup: () -> String) = EngineWiring(settings, lookup).assemble()

    @Test
    fun `a resolved name is used and a fallback only when there is none`() {
        assertEquals("box", HostName.ofRunner { "box" })
        assertEquals("node", HostName.orElse("node") { throw UnknownHostException() })
    }

    @Test
    fun `two machines without a resolvable name cannot share one runner id`() {
        val unresolved = { throw UnknownHostException() }
        node(unresolved).use { first ->
            first.start()
            node(unresolved).use { assertFailsWith<DuplicateRunnerId> { it.start() } }
        }
    }

    @Test
    fun `a node started again on the same host takes its id over`() {
        node { "box" }.use { first ->
            first.start()
            node { "box" }.use { it.start() }
        }
    }
}
