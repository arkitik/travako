package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.CLUSTER
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.engine.spec
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.ClaimResult
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.NewJob
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** A claim store that counts calls and can be told to fail. */
private class CountingClaims(private val inner: ClaimStore) : ClaimStore by inner {
    var calls = 0
    var failing = false
    var lastLimit = 0

    override fun claimDue(request: ClaimRequest): ClaimResult {
        calls++
        lastLimit = request.limit
        if (failing) error("store down")
        return inner.claimDue(request)
    }
}

internal class PollLoopTest {
    private val kit = StoreKit()
    private val claims = CountingClaims(kit.store)
    private val recorder = Recorder()
    private val received = mutableListOf<Claim>()
    private var free = 5
    private val min = Duration.ofMillis(100)
    private val max = Duration.ofSeconds(5)
    private val settings = PollSettings(CLUSTER, "r1", Duration.ofSeconds(30), 3, min, max)
    private val ports = PollPorts(
        handlers = { HandlerSet(setOf("h"), emptySet(), emptySet()) },
        capacity = { free },
        sink = { claims, _ -> received += claims },
        events = ListenerDispatcher(listOf(recorder)),
    )
    private val loop = PollLoop(claims, kit.store, settings, ports)

    private fun add(key: String, inSeconds: Long) {
        kit.store.upsertJob(NewJob(CLUSTER, spec(key), kit.clock.instant().plusSeconds(inSeconds)))
    }

    @Test
    fun `no free worker means no store call`() {
        free = 0
        assertEquals(max, loop.tick())
        assertEquals(0, claims.calls)
    }

    @Test
    fun `the limit is the free workers capped by the batch size`() {
        loop.tick()
        assertEquals(3, claims.lastLimit)
        free = 2
        loop.tick()
        assertEquals(2, claims.lastLimit)
    }

    @Test
    fun `due jobs are handed to the sink and a full batch polls again at once`() {
        (1..3).forEach { add("j$it", 0) }
        assertEquals(min, loop.tick())
        assertEquals(3, received.size)
    }

    @Test
    fun `the next poll waits until the next due time within the interval bounds`() {
        add("later", 2)
        assertEquals(Duration.ofSeconds(2), loop.tick())
        kit.store.deleteJob(CLUSTER, "later")
        add("far", 3600)
        assertEquals(max, loop.tick())
        add("soon", 0)
        assertEquals(max, loop.tick())
    }

    @Test
    fun `a wake time closer than the minimum interval waits the minimum`() {
        kit.store.upsertJob(NewJob(CLUSTER, spec("x"), kit.clock.instant().plusMillis(10)))
        assertEquals(min, loop.tick())
    }

    @Test
    fun `a store failure backs off exponentially up to the maximum, reports it and recovers by itself`() {
        claims.failing = true
        val delays = (1..8).map { loop.tick() }
        assertEquals(listOf(200L, 400L, 800L, 1600L, 3200L, 5000L, 5000L, 5000L), delays.map { it.toMillis() })
        assertEquals(8, recorder.events.count { it == "storeError:claimDue" })
        claims.failing = false
        add("j", 0)
        loop.tick()
        assertEquals(1, received.size)
        assertTrue(loop.tick() >= min)
    }
}
