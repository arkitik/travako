package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.loop.RunningWork
import io.arkitik.travako.store.Claim
import java.time.Duration
import java.time.Instant
import java.util.concurrent.atomic.AtomicBoolean

/** What a job sees about its run. Cancelled on shutdown, timeout or a lost lease. */
internal class RunContext(
    private val claim: Claim,
    override val runnerId: String,
    override val leasedAt: Long = System.nanoTime(),
) : RunningWork {
    private val cancelled = AtomicBoolean(false)
    private val expired = AtomicBoolean(false)
    private val leaseLost = AtomicBoolean(false)

    @Volatile
    private var sawCancel = false

    @Volatile
    private var stopping = false

    @Volatile
    private var thread: Thread? = null

    override val jobKey: String get() = claim.job.spec.key
    override val handler: String get() = claim.job.spec.handler
    override val createdAt: Instant get() = claim.job.createdAt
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
    /** Reading true is remembered: the job may have stopped early because of it (see [wasCutShort]). */
    override val isCancelled: Boolean get() = cancelled.get().also { if (it) sawCancel = true }

    /** True once the lease was given up as lost. */
    val isLeaseLost: Boolean get() = leaseLost.get()

    override fun cancel() = cancelled.set(true)

    override fun loseLease(): Boolean {
        cancel()
        return leaseLost.compareAndSet(false, true)
    }

    /** Shutdown: the node is going away, so however the job returns, its work is not known to be complete. */
    fun shutDown() {
        stopping = true
        cancel()
    }

    /**
     * True when the run was stopped by shutdown or saw that it was cancelled, so it must run again. A timeout is a
     * failure, not a hand back; a job that never saw a lost lease ran to its end.
     */
    fun wasCutShort(): Boolean = !expired.get() && (stopping || sawCancel)

    fun timedOut() = expired.set(true)

    /** Remembers the worker thread so that shutdown can interrupt it. */
    fun bind(worker: Thread?) {
        thread = worker
    }

    fun interrupt() {
        thread?.interrupt()
    }
}
