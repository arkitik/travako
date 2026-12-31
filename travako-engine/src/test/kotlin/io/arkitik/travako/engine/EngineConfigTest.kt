package io.arkitik.travako.engine

import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

internal class EngineConfigTest {
    private fun message(block: () -> Unit): String = assertFailsWith<IllegalArgumentException> { block() }.message!!

    @Test
    fun `defaults follow the contract`() {
        val config = EngineConfig()
        assertEquals(Duration.ofMillis(100), config.pollMinInterval)
        assertEquals(Duration.ofSeconds(5), config.pollMaxInterval)
        assertEquals(Duration.ofSeconds(10), config.heartbeatInterval)
        assertEquals(Duration.ofSeconds(30), config.lease)
        assertEquals(Duration.ofSeconds(30), config.shutdownTimeout)
        assertEquals(Duration.ofSeconds(30), config.misfireThreshold)
        assertEquals(Duration.ofHours(1), config.housekeepingInterval)
        assertEquals(Duration.ofDays(2), config.retainDone)
        assertEquals(Duration.ofDays(1), config.retainRunners)
        assertEquals(Duration.ofMinutes(1), config.negativeCache)
        assertEquals(SyncMode.DECLARED_WINS, config.sync)
    }

    @Test
    fun `poll intervals must be positive and ordered`() {
        assertTrue(message { EngineConfig(pollMinInterval = Duration.ZERO) }.contains("poll.minInterval"))
        assertTrue(message { EngineConfig(pollMaxInterval = Duration.ofMillis(10)) }.contains("poll.maxInterval"))
        assertTrue(message { EngineConfig(pollBatchSize = 0) }.contains("poll.batchSize"))
    }

    @Test
    fun `lease below three heartbeats is rejected with a message naming both`() {
        val text = message { EngineConfig(lease = Duration.ofSeconds(29)) }
        assertTrue(text.contains("lease") && text.contains("heartbeat.interval"), text)
        EngineConfig(lease = Duration.ofSeconds(30))
    }

    @Test
    fun `durations that must not be negative`() {
        val negative = Duration.ofSeconds(-1)
        assertTrue(message { EngineConfig(shutdownTimeout = negative) }.contains("shutdownTimeout"))
        assertTrue(message { EngineConfig(misfireThreshold = negative) }.contains("misfireThreshold"))
        assertTrue(message { EngineConfig(retainDone = negative) }.contains("retainDone"))
        assertTrue(message { EngineConfig(retainRunners = negative) }.contains("retainRunners"))
        assertTrue(message { EngineConfig(negativeCache = negative) }.contains("negativeCache"))
        // Zero would make a node claim and release the job it cannot run without a pause.
        assertTrue(message { EngineConfig(negativeCache = Duration.ZERO) }.contains("negativeCache"))
        assertTrue(message { EngineConfig(housekeepingInterval = Duration.ZERO) }.contains("housekeeping.interval"))
        assertTrue(message { EngineConfig(heartbeatInterval = Duration.ZERO) }.contains("heartbeat.interval"))
    }
}
