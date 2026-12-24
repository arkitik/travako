package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.loop.RunningWork
import io.arkitik.travako.store.Claim
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/** What a job sees about its run. Cancelled on shutdown, timeout or a lost lease. */
internal class RunContext(private val claim: Claim, override val runnerId: String) : RunningWork {
    private val cancelled = AtomicBoolean(false)
    private val expired = AtomicBoolean(false)

    @Volatile
    private var thread: Thread? = null

    override val jobKey: String get() = claim.job.spec.key
    override val handler: String get() = claim.job.spec.handler
    override val params: Map<String, String> get() = claim.job.spec.params
    override val scheduledAt: Instant get() = claim.scheduledAt

    /** `JobSpec.timeout`, null for none. */
    val timeout: Duration? get() = claim.job.spec.timeout

    /** True once the timeout fired; the run then counts as a failure, not as a hand back. */
    val isTimedOut: Boolean get() = expired.get()

    /** The row counts failed tries so far, so the first try is 1. */
    override val attempt: Int get() = claim.job.attempt + 1
    override val fence: Long get() = claim.fence
    override val idempotencyKey: String get() = "${claim.job.cluster}/$jobKey/${claim.scheduledAt}"
    override val isCancelled: Boolean get() = cancelled.get()

    override fun cancel() = cancelled.set(true)

    fun timedOut() = expired.set(true)

    /** Remembers the worker thread so that shutdown can interrupt it. */
    fun bind(worker: Thread?) {
        thread = worker
    }

    fun interrupt() {
        thread?.interrupt()
    }
}
