package io.arkitik.travako.spring

import io.arkitik.travako.store.exposed.SchemaMode
import org.springframework.boot.context.properties.source.InvalidConfigurationPropertyValueException
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertSame
import kotlin.test.assertTrue

/** SC-002, FR-002, FR-009: every rule fails at startup with a message that names the key. */
internal class PropertyRulesTest {
    private val ok = TravakoProperties(cluster = "billing")

    private fun rejected(properties: TravakoProperties): InvalidConfigurationPropertyValueException =
        assertFailsWith { PropertyRules.validate(properties) }

    private fun assertRejects(key: String, properties: TravakoProperties) {
        assertEquals("arkitik.travako.$key", rejected(properties).name, key)
    }

    @Test
    fun `valid defaults pass and are returned`() {
        assertSame(ok, PropertyRules.validate(ok))
    }

    @Test
    fun `a missing or blank cluster is rejected and named`() {
        assertRejects("cluster", TravakoProperties())
        assertRejects("cluster", TravakoProperties(cluster = "  "))
        assertTrue(rejected(TravakoProperties()).reason.orEmpty().contains("required"))
    }

    @Test
    fun `a lease shorter than three heartbeats is rejected with the rule explained`() {
        val failure = rejected(ok.copy(heartbeat = Duration.ofSeconds(10), lease = Duration.ofSeconds(29)))
        assertEquals("arkitik.travako.lease", failure.name)
        assertTrue(failure.reason.orEmpty().contains("3 times arkitik.travako.heartbeat"), failure.reason)
        PropertyRules.validate(ok.copy(heartbeat = Duration.ofSeconds(10), lease = Duration.ofSeconds(30)))
    }

    @Test
    fun `worker, poll and runner id limits are rejected`() {
        assertRejects("workers", ok.copy(workers = 0))
        assertRejects("runner-id", ok.copy(runnerId = " "))
        assertRejects("poll.min-interval", ok.copy(poll = ok.poll.copy(minInterval = Duration.ZERO)))
        assertRejects(
            "poll.max-interval",
            ok.copy(poll = ok.poll.copy(minInterval = Duration.ofSeconds(2), maxInterval = Duration.ofSeconds(1))),
        )
        assertRejects("poll.batch-size", ok.copy(poll = ok.poll.copy(batchSize = 0)))
    }

    @Test
    fun `negative or zero durations are rejected where they make no sense`() {
        assertRejects("heartbeat", ok.copy(heartbeat = Duration.ZERO))
        assertRejects("shutdown-timeout", ok.copy(shutdownTimeout = Duration.ofSeconds(-1)))
        assertRejects("misfire-threshold", ok.copy(misfireThreshold = Duration.ofSeconds(-1)))
        assertRejects("housekeeping.interval", ok.copy(housekeeping = ok.housekeeping.copy(interval = Duration.ZERO)))
        assertRejects(
            "housekeeping.retain-done",
            ok.copy(housekeeping = ok.housekeeping.copy(retainDone = Duration.ofDays(-1))),
        )
        assertRejects(
            "class-handlers.negative-cache",
            ok.copy(classHandlers = ok.classHandlers.copy(negativeCache = Duration.ofSeconds(-1))),
        )
        assertRejects(
            "class-handlers.negative-cache",
            ok.copy(classHandlers = ok.classHandlers.copy(negativeCache = Duration.ZERO)),
        )
    }

    @Test
    fun `a blank package of the allow-list is rejected`() {
        assertRejects(
            "class-handlers.instantiate-packages",
            ok.copy(classHandlers = ok.classHandlers.copy(instantiatePackages = listOf("com.a", " "))),
        )
    }

    @Test
    fun `the store settings reject a bad table prefix and name the setting`() {
        val bad = TravakoProperties.Exposed(tablePrefix = "1bad")
        val failure = assertFailsWith<InvalidConfigurationPropertyValueException> { PropertyRules.storeConfig(bad) }
        assertEquals("arkitik.travako.store.exposed.table-prefix", failure.name)
        val good = PropertyRules.storeConfig(
            TravakoProperties.Exposed("app_", SchemaMode.VALIDATE),
        )
        assertEquals("app_", good.tablePrefix)
        assertEquals(SchemaMode.VALIDATE, good.schemaMode)
    }
}
