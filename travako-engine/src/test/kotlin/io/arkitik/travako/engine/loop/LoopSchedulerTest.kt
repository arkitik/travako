package io.arkitik.travako.engine.loop

import io.arkitik.travako.engine.captureLogs
import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import java.util.concurrent.CountDownLatch
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

internal class LoopSchedulerTest {
    private val clock = MutableClock()
    private val manual = ManualScheduler(clock)
    private val scheduler = LoopScheduler(manual)
    private val ticks = mutableListOf<Long>()

    private fun loop(delay: Duration = Duration.ofSeconds(10)) = Loop {
        ticks += Duration.between(MutableClock().instant(), clock.instant()).seconds
        delay
    }

    @Test
    fun `the first tick runs at once and the next after the returned delay`() {
        scheduler.start(loop())
        manual.advance(Duration.ZERO)
        manual.advance(Duration.ofSeconds(25))
        assertEquals(listOf(0L, 10L, 20L), ticks)
    }

    @Test
    fun `wake runs the next tick now and replaces the planned one`() {
        val handle = scheduler.start(loop())
        manual.advance(Duration.ofSeconds(3))
        handle.wake()
        manual.advance(Duration.ZERO)
        assertEquals(listOf(0L, 3L), ticks)
        manual.advance(Duration.ofSeconds(10))
        assertEquals(listOf(0L, 3L, 13L), ticks)
    }

    @Test
    fun `stop ends the loop`() {
        val handle = scheduler.start(loop())
        manual.advance(Duration.ofSeconds(1))
        handle.stop()
        manual.advance(Duration.ofSeconds(60))
        assertEquals(listOf(0L), ticks)
        assertEquals(0, manual.pending())
    }

    @Test
    fun `waiting for a stopped loop ends at its bound while a tick hangs, and succeeds once the tick is over`() {
        val hang = CountDownLatch(1)
        val ticking = CountDownLatch(1)
        val handle = scheduler.start(Loop { ticking.countDown(); hang.await(); Duration.ZERO })
        val tick = thread { manual.advance(Duration.ZERO) }
        ticking.await()
        handle.stop()
        assertFalse(handle.awaitStopped(Duration.ofMillis(50)))
        hang.countDown()
        assertTrue(handle.awaitStopped(Duration.ofSeconds(10)))
        tick.join()
    }

    @Test
    fun `a failing tick is retried after a second and does not end the loop`() {
        var calls = 0
        scheduler.start(Loop { if (calls++ == 0) error("boom") else Duration.ofSeconds(10) })
        manual.advance(Duration.ofSeconds(2))
        assertEquals(2, calls)
    }

    @Test
    fun `a wake during a tick takes no thread and runs the loop again right after that tick`() {
        lateinit var handle: LoopHandle
        var plannedDuringTick = -1
        handle = scheduler.start(
            Loop {
                ticks += ticks.size.toLong()
                if (ticks.size == 1) {
                    handle.wake()
                    plannedDuringTick = manual.pending()
                }
                Duration.ofSeconds(10)
            },
        )
        manual.advance(Duration.ZERO)
        assertEquals(0, plannedDuringTick)
        assertEquals(2, ticks.size)
    }

    @Test
    fun `an Error from a tick does not leave the loop stuck`() {
        var calls = 0
        val handle = scheduler.start(
            Loop { if (calls++ == 0) throw NotImplementedError("bug") else Duration.ofSeconds(10) },
        )
        val logged = captureLogs { assertFailsWith<NotImplementedError> { manual.advance(Duration.ZERO) } }
        assertTrue(logged.any { it.formattedMessage.contains("Loop tick failed with an error") })
        handle.wake()
        manual.advance(Duration.ZERO)
        assertEquals(2, calls)
    }
}
