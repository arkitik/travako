package io.arkitik.travako.engine.event

import io.arkitik.travako.JobContext
import io.arkitik.travako.TravakoListener
import io.arkitik.travako.engine.Recorder
import io.arkitik.travako.engine.StoreKit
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
}
