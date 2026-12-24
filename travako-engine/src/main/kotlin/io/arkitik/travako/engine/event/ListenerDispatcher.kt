package io.arkitik.travako.engine.event

import io.arkitik.travako.JobContext
import io.arkitik.travako.TravakoListener
import org.slf4j.LoggerFactory
import java.time.Duration
import java.time.Instant

/**
 * Fans every event out to all listeners. A listener that throws (an Exception or an Error) is logged and skipped;
 * it never reaches scheduling (FR-020).
 */
internal class ListenerDispatcher(private val listeners: List<TravakoListener>) : TravakoListener {
    private val log = LoggerFactory.getLogger(ListenerDispatcher::class.java)

    // Suppressed on purpose: a listener is foreign code, and any exception or Error from it must stay out of
    // scheduling. A virtual machine error (out of memory, stack overflow) is not contained: it goes on.
    @Suppress("TooGenericExceptionCaught")
    private fun each(event: String, call: (TravakoListener) -> Unit) {
        for (listener in listeners) {
            try {
                call(listener)
            } catch (e: VirtualMachineError) {
                throw e
            } catch (e: Throwable) {
                log.warn("Listener {} failed in {}", listener.javaClass.name, event, e)
            }
        }
    }

    override fun onClaimed(ctx: JobContext) = each("onClaimed") { it.onClaimed(ctx) }

    override fun onStarted(ctx: JobContext) = each("onStarted") { it.onStarted(ctx) }

    override fun onSucceeded(ctx: JobContext, took: Duration) = each("onSucceeded") { it.onSucceeded(ctx, took) }

    override fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) =
        each("onFailed") { it.onFailed(ctx, error, willRetry) }

    override fun onSkipped(jobKey: String, scheduledAt: Instant) =
        each("onSkipped") { it.onSkipped(jobKey, scheduledAt) }

    override fun onLeaseLost(ctx: JobContext) = each("onLeaseLost") { it.onLeaseLost(ctx) }

    override fun onHandlerMissing(jobKey: String, handler: String) =
        each("onHandlerMissing") { it.onHandlerMissing(jobKey, handler) }

    override fun onStoreError(operation: String, error: Throwable) =
        each("onStoreError") { it.onStoreError(operation, error) }
}
