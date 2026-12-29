package io.arkitik.travako.engine.event

import ch.qos.logback.classic.Level
import io.arkitik.travako.JobContext
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
import io.arkitik.travako.engine.captureLogs
import java.time.Duration
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** A listener that throws from every event. */
private class ThrowingListener : TravakoListener {
    override fun onClaimed(ctx: JobContext) = error("claimed")
    override fun onStarted(ctx: JobContext) = error("started")
    override fun onSucceeded(ctx: JobContext, took: Duration) = error("succeeded")
    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) = error("failed")
    override fun onSkipped(jobKey: String, scheduledAt: Instant) = error("skipped")
    override fun onLeaseLost(ctx: JobContext) = error("leaseLost")
    override fun onHandlerMissing(jobKey: String, handler: String) = error("missing")
    override fun onStoreError(operation: String, error: Throwable) = error("storeError")
}

internal class ListenerDispatcherTest {
    private val first = Recorder()
    private val second = Recorder()
    private val kit = StoreKit()
    private val ctx get() = io.arkitik.travako.engine.run.RunContext(kit.claim(), "r1")

    private fun fireAll(dispatcher: ListenerDispatcher) {
        val context = ctx
        dispatcher.onClaimed(context)
        dispatcher.onStarted(context)
        dispatcher.onSucceeded(context, Duration.ZERO)
        dispatcher.onFailed(context, IllegalStateException("x"), true)
        dispatcher.onSkipped("job", Instant.EPOCH)
        dispatcher.onLeaseLost(context)
        dispatcher.onHandlerMissing("job", "h")
        dispatcher.onStoreError("op", IllegalStateException("x"))
    }

    @Test
    fun `every event reaches every listener in order`() {
        fireAll(ListenerDispatcher(listOf(first, second)))
        val expected = listOf(
            "claimed:job", "started:job", "succeeded:job", "failed:job:x:retry=true", "skipped:job",
            "leaseLost:job", "missing:job:h", "storeError:op",
        )
        assertEquals(expected, first.events)
        assertEquals(expected, second.events)
    }

    @Test
    fun `a throwing listener neither stops the others nor reaches the caller`() {
        fireAll(ListenerDispatcher(listOf(ThrowingListener(), first, ThrowingListener(), second)))
        assertEquals(8, first.events.size)
        assertEquals(8, second.events.size)
    }

    @Test
    fun `no listeners is fine`() {
        fireAll(ListenerDispatcher(emptyList()))
    }

    @Test
    fun `an error thrown by a listener is contained too, except a virtual machine error`() {
        val broken = object : TravakoListener {
            override fun onSkipped(jobKey: String, scheduledAt: Instant) = throw NotImplementedError("broken")
        }
        ListenerDispatcher(listOf(broken, first)).onSkipped("job", Instant.EPOCH)
        assertEquals(listOf("skipped:job"), first.events)
        val fatal = object : TravakoListener {
            override fun onSkipped(jobKey: String, scheduledAt: Instant) = throw OutOfMemoryError("fatal")
        }
        assertFailsWith<OutOfMemoryError> { ListenerDispatcher(listOf(fatal, first)).onSkipped("job", Instant.EPOCH) }
    }

    @Test
    fun `failures and store errors are logged with their cause even with no listener`() {
        val context = ctx
        val logged = captureLogs {
            val dispatcher = ListenerDispatcher(emptyList())
            dispatcher.onFailed(context, IllegalStateException("boom"), true)
            dispatcher.onStoreError("claimDue", IllegalStateException("down"))
        }
        assertEquals(listOf(Level.WARN, Level.WARN), logged.map { it.level })
        assertEquals(
            "Job job failed (attempt 1, fence ${context.fence}, will retry: true)", logged[0].formattedMessage,
        )
        assertEquals("Travako operation 'claimDue' failed", logged[1].formattedMessage)
        assertEquals(listOf("boom", "down"), logged.map { it.throwableProxy.message })
    }

    @Test
    fun `claims and successes are logged at debug and skips at info`() {
        val context = ctx
        val logged = captureLogs {
            val dispatcher = ListenerDispatcher(emptyList())
            dispatcher.onClaimed(context)
            dispatcher.onSucceeded(context, Duration.ofMillis(5))
            dispatcher.onSkipped("job", Instant.EPOCH)
        }
        assertEquals(listOf(Level.DEBUG, Level.DEBUG, Level.INFO), logged.map { it.level })
        assertEquals("Job job claimed (fence ${context.fence})", logged[0].formattedMessage)
        assertEquals("Job job succeeded in 5 ms (fence ${context.fence})", logged[1].formattedMessage)
        assertEquals("Job job skipped the fire at 1970-01-01T00:00:00Z (misfire)", logged[2].formattedMessage)
    }
}
