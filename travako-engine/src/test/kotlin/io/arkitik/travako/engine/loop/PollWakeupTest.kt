package io.arkitik.travako.engine.loop

import io.arkitik.travako.store.tck.MutableClock
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals

internal class PollWakeupTest {
    private val clock = MutableClock()
    private val manual = ManualScheduler(clock)
    private var ticks = 0
    private val loop = Loop {
        ticks++
        Duration.ofMinutes(10)
    }

    @Test
    fun `wake before the loop is attached does nothing`() {
        PollWakeup().wake()
        assertEquals(0, ticks)
    }

    @Test
    fun `wake after attach runs the loop now instead of at its planned time`() {
        val wakeup = PollWakeup()
        wakeup.attach(LoopScheduler(manual).start(loop))
        manual.advance(Duration.ofSeconds(1))
        wakeup.wake()
        manual.advance(Duration.ofSeconds(1))
        assertEquals(2, ticks)
    }
}
