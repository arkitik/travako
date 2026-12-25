package io.arkitik.travako.spring

import io.arkitik.travako.engine.SyncMode
import io.arkitik.travako.store.exposed.ClaimStrategy
import io.arkitik.travako.store.exposed.SchemaMode
import org.springframework.boot.context.properties.EnableConfigurationProperties
import org.springframework.boot.test.context.runner.ApplicationContextRunner
import org.springframework.context.annotation.Configuration
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

@Configuration(proxyBeanMethods = false)
@EnableConfigurationProperties(TravakoProperties::class)
internal class BindOnly

/** US3 scenario 1: only the cluster is set and everything else has the documented default (data-model.md). */
class TravakoPropertiesTest {
    private val binding = ApplicationContextRunner().withUserConfiguration(BindOnly::class.java)

    @Test
    fun `with only the cluster set the engine settings have their documented defaults`() {
        binding.withPropertyValues("arkitik.travako.cluster=billing").run { ctx ->
            val p = ctx.getBean(TravakoProperties::class.java)
            assertEquals("billing", p.cluster)
            assertNull(p.runnerId)
            assertEquals(10, p.workers)
            assertEquals(Duration.ofMillis(100), p.poll.minInterval)
            assertEquals(Duration.ofSeconds(5), p.poll.maxInterval)
            assertNull(p.poll.batchSize)
            assertEquals(Duration.ofSeconds(10), p.heartbeat)
            assertEquals(Duration.ofSeconds(30), p.lease)
            assertEquals(Duration.ofSeconds(30), p.shutdownTimeout)
            assertEquals(Duration.ofSeconds(30), p.misfireThreshold)
            assertEquals(SyncMode.DECLARED_WINS, p.sync)
        }
    }

    @Test
    fun `with only the cluster set the handler, housekeeping, store and metrics settings have their defaults`() {
        binding.withPropertyValues("arkitik.travako.cluster=billing").run { ctx ->
            val p = ctx.getBean(TravakoProperties::class.java)
            assertEquals(true, p.classHandlers.enabled)
            assertEquals(emptyList(), p.classHandlers.instantiatePackages)
            assertEquals(Duration.ofMinutes(1), p.classHandlers.negativeCache)
            assertEquals(Duration.ofHours(1), p.housekeeping.interval)
            assertEquals(Duration.ofDays(2), p.housekeeping.retainDone)
            assertEquals(Duration.ofDays(1), p.housekeeping.retainRunners)
            assertEquals("", p.store.exposed.tablePrefix)
            assertEquals(SchemaMode.NONE, p.store.exposed.schemaMode)
            assertEquals(ClaimStrategy.PORTABLE, p.store.exposed.claimStrategy)
            assertNull(p.store.exposed.dataSourceBean)
            assertEquals(true, p.metrics.enabled)
        }
    }

    @Test
    fun `engine settings bind with relaxed names, durations in both styles and enums`() {
        binding.withPropertyValues(
            "arkitik.travako.cluster=billing",
            "arkitik.travako.runner-id=node-1",
            "arkitik.travako.workers=3",
            "arkitik.travako.poll.batch-size=7",
            "arkitik.travako.heartbeat=PT15S",
            "arkitik.travako.lease=45s",
            "arkitik.travako.sync=create-only",
        ).run { ctx ->
            val p = ctx.getBean(TravakoProperties::class.java)
            assertEquals("node-1", p.runnerId)
            assertEquals(3, p.workers)
            assertEquals(7, p.poll.batchSize)
            assertEquals(Duration.ofSeconds(15), p.heartbeat)
            assertEquals(Duration.ofSeconds(45), p.lease)
            assertEquals(SyncMode.CREATE_ONLY, p.sync)
        }
    }

    @Test
    fun `lists, store settings and the metrics switch bind with relaxed names`() {
        binding.withPropertyValues(
            "arkitik.travako.cluster=billing",
            "arkitik.travako.class-handlers.instantiate-packages=com.a,com.b",
            "arkitik.travako.store.exposed.claim-strategy=skip-locked",
            "arkitik.travako.store.exposed.schema-mode=validate",
            "arkitik.travako.store.exposed.data-source-bean=billingDb",
            "arkitik.travako.metrics.enabled=false",
        ).run { ctx ->
            val p = ctx.getBean(TravakoProperties::class.java)
            assertEquals(listOf("com.a", "com.b"), p.classHandlers.instantiatePackages)
            assertEquals(ClaimStrategy.SKIP_LOCKED, p.store.exposed.claimStrategy)
            assertEquals(SchemaMode.VALIDATE, p.store.exposed.schemaMode)
            assertEquals("billingDb", p.store.exposed.dataSourceBean)
            assertEquals(false, p.metrics.enabled)
        }
    }

    @Test
    fun `removed v3 keys are ignored and do not stop the application`() {
        binding.withPropertyValues(
            "arkitik.travako.cluster=billing",
            "arkitik.travako.leader.enabled=true",
            "arkitik.travako.runner.duplication-detection=true",
            "arkitik.travako.thread-pool.core-size=4",
        ).run { ctx -> assertTrue(ctx.startupFailure == null, ctx.startupFailure?.toString()) }
    }

    @Test
    fun `the sync mode accepts the three documented values`() {
        listOf("declared-wins" to SyncMode.DECLARED_WINS, "create-only" to SyncMode.CREATE_ONLY, "off" to SyncMode.OFF)
            .forEach { (text, mode) ->
                binding.withPropertyValues("arkitik.travako.sync=$text").run { ctx ->
                    assertEquals(mode, ctx.getBean(TravakoProperties::class.java).sync, text)
                }
            }
    }
}
