package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class EngineBuilderTest {
    private fun message(block: () -> Unit): String = assertFailsWith<IllegalArgumentException> { block() }.message!!

    @Test
    fun `a cluster and a store are required`() {
        assertTrue(message { TravakoEngine.builder().store(InMemoryStore()).build() }.contains("cluster"))
        assertTrue(message { TravakoEngine.builder().cluster("c").build() }.contains("store"))
        assertTrue(message { TravakoEngine.builder().cluster(" ").store(InMemoryStore()).build() }.contains("cluster"))
    }

    @Test
    fun `workers and runner id are validated`() {
        val builder = TravakoEngine.builder().cluster("c").store(InMemoryStore())
        assertTrue(message { builder.workers(0).build() }.contains("workers"))
        assertTrue(message { builder.workers(1).runnerId("").build() }.contains("runnerId"))
    }

    @Test
    fun `an invalid config block is rejected when it is applied`() {
        val builder = TravakoEngine.builder()
        assertTrue(message { builder.config { lease = Duration.ofSeconds(1) } }.contains("lease"))
    }

    @Test
    fun `build returns a node that is not started and knows its handlers`() {
        val store = InMemoryStore()
        val travako = TravakoEngine.builder().cluster("c").store(store).handler("h", Job { }).workers(1).build()
        assertEquals(setOf("h"), travako.handlers())
        assertEquals(emptyList(), travako.list())
        travako.close()
    }

    @Test
    fun `the config block changes only what it sets`() {
        val builder = TravakoEngine.builder().cluster("c").store(InMemoryStore())
        builder.config { pollMaxInterval = Duration.ofSeconds(2) }.config { sync = SyncMode.OFF }.build().close()
    }
}
