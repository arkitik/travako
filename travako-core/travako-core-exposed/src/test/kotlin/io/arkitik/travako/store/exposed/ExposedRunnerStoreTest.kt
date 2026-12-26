package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.RunnerInfo
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ExposedRunnerStoreTest {
    private val db = TestDatabase()
    private val store = db.store()
    private val info get() = RunnerInfo("c", "r1", "host", db.clock.instant(), "4.0")

    @Test
    fun `register and deregister keep one observation row with its state`() {
        store.registerRunner(info)
        store.registerRunner(info)
        assertEquals("1", db.scalar("SELECT COUNT(*) FROM travako_runner"))
        assertEquals("UP", db.scalar("SELECT runner_state FROM travako_runner"))
        store.deregisterRunner("c", "r1")
        assertEquals("DOWN", db.scalar("SELECT runner_state FROM travako_runner"))
    }

    @Test
    fun `a heartbeat of an unknown runner reports it and extends nothing`() {
        val result = store.heartbeat("c", "nobody", db.clock.instant().plusSeconds(30))
        assertEquals(false to 0, result.runnerKnown to result.leasesExtended)
    }
}
