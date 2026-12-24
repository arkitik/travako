package io.arkitik.travako.store.exposed

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.engine.TravakoEngine
import io.arkitik.travako.jobSpec
import java.time.Clock
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ConcurrentLinkedQueue
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Three engines over one database, on every database. Two nodes have a clock ten minutes off, one early and one late;
 * every store reads the database clock, so the nodes agree on time, no fire runs early and none runs twice (spec
 * User Story 1, SC-004).
 */
// Abstract so that JUnit runs only the per-database subclasses of each scenario.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class ThreeNodeScenarios(target: TestTarget) : ScenarioBase(target) {
    private val runs = ConcurrentLinkedQueue<Triple<String, Instant, Instant>>()
    private val nodesSeen: MutableSet<String> = ConcurrentHashMap.newKeySet()

    private fun engine(id: String, nodeClock: Clock, store: ExposedStore) = TravakoEngine.builder()
        .cluster("c").store(store).runnerId(id).workers(2).clock(nodeClock)
        .config {
            pollMinInterval = Duration.ofMillis(20)
            pollMaxInterval = Duration.ofMillis(100)
            heartbeatInterval = Duration.ofMillis(200)
            housekeepingInterval = Duration.ofSeconds(1)
            lease = Duration.ofSeconds(5)
        }
        .handler("tick", Job { ctx ->
            nodesSeen += id
            runs += Triple(ctx.jobKey, ctx.scheduledAt, store.now())
        })
        .build()

    @Test
    fun `three nodes with wrong clocks run each fire once and never early`() {
        val system = Clock.systemUTC()
        val stores = List(NODES) { realStore() }
        val nodeClocks = listOf(system, Clock.offset(system, SKEW), Clock.offset(system, SKEW.negated()))
        val nodes = nodeClocks.mapIndexed { i, c -> engine("n$i", c, stores[i]) }
        val spread = Duration.between(nodeClocks[2].instant(), nodeClocks[1].instant())
        assertTrue(spread >= SKEW.multipliedBy(2).minusSeconds(1), "the node clocks are not skewed: $spread")
        nodes.forEach { it.start() }
        nodes[0].schedule(jobSpec("tick-job", "tick") { schedule(Schedule.every(Duration.ofMillis(250))) })
        Thread.sleep(RUN_MILLIS)
        val clocks = stores.map { it.now() }
        nodes.forEach { it.close() }

        assertTrue(Duration.between(clocks.min(), clocks.max()) < Duration.ofSeconds(2), "store clocks differ: $clocks")
        val fires = runs.map { it.second }
        assertTrue(fires.size >= MIN_RUNS, "only ${fires.size} runs")
        assertEquals(fires.size, fires.toSet().size, "a fire ran twice")
        assertTrue(runs.all { !it.third.isBefore(it.second.minusMillis(TOLERANCE_MS)) }, "a fire ran early")
        assertTrue(nodesSeen.isNotEmpty())
    }

    private companion object {
        const val NODES = 3
        const val RUN_MILLIS = 4_000L
        const val MIN_RUNS = 8
        const val TOLERANCE_MS = 50L
        val SKEW: Duration = Duration.ofMinutes(10)
    }
}

internal class H2ThreeNodeScenarios : ThreeNodeScenarios(H2Target())
internal class PostgresThreeNodeScenarios : ThreeNodeScenarios(POSTGRES)
internal class MysqlThreeNodeScenarios : ThreeNodeScenarios(MYSQL)
internal class OracleThreeNodeScenarios : ThreeNodeScenarios(ORACLE)
