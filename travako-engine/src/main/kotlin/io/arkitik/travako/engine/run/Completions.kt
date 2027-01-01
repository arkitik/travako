package io.arkitik.travako.engine.run

import io.arkitik.travako.engine.event.ListenerDispatcher
import io.arkitik.travako.store.Claim
import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.Outcome
import org.slf4j.LoggerFactory
import java.util.concurrent.ConcurrentLinkedQueue

/** How many refusals of a [Outcome.Failed] count as poison before its error text is shortened. */
internal const val COMPLETE_ATTEMPTS = 3
private const val FALLBACK_ERROR_LENGTH = 200
private const val LOG_EVERY = 20
private val NOT_ASCII = Regex("[^ -~]")

/**
 * Stores the outcome of a run. When the store cannot be reached the outcome is kept and tried again on every
 * heartbeat: the row stays RUNNING (its lease is still extended, store-spi rule 7) until the outcome is stored, so a
 * database blip neither loses a result nor leaves a job running for good. The fence rejects an outcome whose lease was
 * lost in the meantime.
 *
 * An outage never changes or drops an outcome: a Succeeded, Skipped, Released or Interrupted outcome is kept and
 * retried for as long as it takes (the log is throttled, every refusal is reported with `onStoreError`). Only a Failed
 * outcome can be poison, for example an error text the column cannot hold. A refusal counts towards that only in a
 * beat where the store answered the heartbeat (`storeReachable`); after [COMPLETE_ATTEMPTS] such refusals the error
 * text is cut short, reduced to ASCII and tried again, keeping the retry and next-fire of the outcome. A refused entry
 * does not hold back the ones behind it while the store is reachable. Nothing is ever dropped because of a refusal: a
 * dropped outcome would leave the row RUNNING with a lease this node keeps extending.
 */
internal class Completions(private val claims: ClaimStore, private val events: ListenerDispatcher) {
    private val log = LoggerFactory.getLogger(Completions::class.java)
    private val queue = ConcurrentLinkedQueue<Pending>()

    private class Pending(val claim: Claim, var outcome: Outcome) {
        var counted = 0
        var refusals = 0
        var shortened = false
    }

    /** False when the store refused the outcome because the lease was lost; a store failure is kept for [flush]. */
    // Suppressed on purpose: a store may fail with any exception; the outcome is then kept and retried.
    @Suppress("TooGenericExceptionCaught")
    fun complete(claim: Claim, outcome: Outcome): Boolean = try {
        claims.complete(claim, outcome)
    } catch (e: Exception) {
        events.onStoreError("complete", e)
        queue += Pending(claim, outcome)
        true
    }

    /**
     * Tries the kept outcomes again. [storeReachable] says the store answered in this beat, so a refusal is the
     * outcome's own fault and the queue goes on with the next one; otherwise it stops at the first refusal.
     */
    // Suppressed on purpose: the store refuses the outcome; it stays queued.
    @Suppress("TooGenericExceptionCaught")
    fun flush(storeReachable: Boolean) {
        for (next in queue.toList()) {
            try {
                if (!claims.complete(next.claim, next.outcome)) {
                    log.warn("Outcome of job {} dropped: its lease was lost meanwhile", next.claim.job.spec.key)
                }
                queue.remove(next)
            } catch (e: Exception) {
                refused(next, e, storeReachable)
                if (!storeReachable) return
            }
        }
    }

    private fun refused(pending: Pending, error: Exception, storeReachable: Boolean) {
        events.onStoreError("complete", error)
        if (pending.refusals++ % LOG_EVERY == 0) {
            log.warn("The store refused the outcome of job {} (kept, {} times)", pending.claim.job.spec.key,
                pending.refusals, error)
        }
        val outcome = pending.outcome
        if (!storeReachable || outcome !is Outcome.Failed || pending.shortened) return
        if (++pending.counted >= COMPLETE_ATTEMPTS) {
            pending.outcome = outcome.copy(error = outcome.error?.take(FALLBACK_ERROR_LENGTH)?.replace(NOT_ASCII, "?"))
            pending.shortened = true
        }
    }

    fun pending(): Int = queue.size
}
