package io.arkitik.travako.engine

import io.arkitik.travako.Job
import io.arkitik.travako.Schedule
import io.arkitik.travako.Travako
import io.arkitik.travako.jobSpec
import io.arkitik.travako.store.memory.InMemoryStore
import java.time.Duration
import java.time.Instant
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * User Story 2 (SC-002): three nodes share one store and 100 jobs; every due moment runs exactly once and a job
 * never overlaps itself. Real time with short intervals; the store contract covers the claim race itself.
 */
internal class MultiEngineTest {
    private val store = InMemoryStore()
    private val nodes = mutableListOf<Travako>()
    private val runs = CopyOnWriteArrayList<Triple<String, String, Instant>>()
    private val active = ConcurrentHashMap<String, AtomicInteger>()
    private val overlaps = AtomicInteger()

    private val handler = Job { ctx ->
        if (active.computeIfAbsent(ctx.jobKey) { AtomicInteger() }.incrementAndGet() > 1) overlaps.incrementAndGet()
        Thread.sleep(5)
        runs += Triple(ctx.jobKey, ctx.runnerId, ctx.scheduledAt)
        active.getValue(ctx.jobKey).decrementAndGet()
    }

    @AfterTest
    fun stop() = nodes.forEach { it.close() }

    private fun node(id: String): Travako = TravakoEngine.builder()
        .cluster("c").store(store).runnerId(id).workers(4).handler("work", handler)
        .config { pollMinInterval = Duration.ofMillis(5); pollMaxInterval = Duration.ofMillis(40) }
        .build().also { nodes += it; it.start() }

    private fun waitUntil(timeout: Duration, condition: () -> Boolean) {
        val end = System.nanoTime() + timeout.toNanos()
        while (!condition() && System.nanoTime() < end) Thread.sleep(10)
    }

    @Test
    fun `one hundred once jobs each run exactly once across three nodes`() {
        val all = listOf(node("n1"), node("n2"), node("n3"))
        val now = Instant.now()
        repeat(100) { all[it % 3].schedule(jobSpec("once$it", "work") { schedule(Schedule.once(now)) }) }
        waitUntil(Duration.ofSeconds(20)) { runs.size >= 100 }
        Thread.sleep(300)
        assertEquals(100, runs.size)
        assertEquals(100, runs.map { it.first }.toSet().size)
        assertTrue(runs.map { it.second }.toSet().size > 1, "work was shared between nodes")
    }

    @Test
    fun `recurring jobs run every due moment once and never overlap`() {
        val all = listOf(node("n1"), node("n2"), node("n3"))
        val every = Schedule.every(Duration.ofMillis(200))
        repeat(100) { all[it % 3].schedule(jobSpec("rate$it", "work") { schedule(every) }) }
        waitUntil(Duration.ofSeconds(20)) { runs.size >= 400 }
        nodes.forEach { it.close() }
        val moments = runs.map { it.first to it.third }
        assertEquals(moments.size, moments.toSet().size, "a due moment ran twice")
        assertEquals(0, overlaps.get())
        assertTrue(runs.map { it.first }.toSet().size == 100, "every job ran")
    }
}
