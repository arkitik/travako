package io.arkitik.travako.store.memory

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.JobRecord
import io.arkitik.travako.store.RunnerInfo
import io.arkitik.travako.store.StoreClock
import java.time.Clock
import java.time.Instant
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock

/** A runner row: its info, whether it is up, and its last heartbeat. */
internal data class RunnerRow(val info: RunnerInfo, val up: Boolean, val lastHeartbeat: Instant)

/**
 * All rows of an [InMemoryStore] behind one lock (research R10): every store method takes the lock, works and
 * releases it, so each operation is atomic like the SQL statements of the design.
 */
internal class InMemoryState(private val clock: Clock) : StoreClock {
    private val lock = ReentrantLock()
    val jobs: MutableMap<Pair<String, String>, JobRecord> = linkedMapOf()
    val runners: MutableMap<Pair<String, String>, RunnerRow> = linkedMapOf()

    override fun now(): Instant = clock.instant()

    fun <T> atomically(block: () -> T): T = lock.withLock(block)

    /** Releases every job owned by [runnerId] (its fire time is unchanged); returns the count. */
    fun releaseJobsOf(cluster: String, runnerId: String): Int {
        val owned = jobs.values.filter { it.cluster == cluster && it.owner == runnerId }
        owned.forEach { jobs[it.cluster to it.spec.key] = it.released(now()) }
        return owned.size
    }
}

/**
 * On a first try, records that the fire was started (see `Outcome.Interrupted`). A next fire after [now] was set by a
 * reschedule during the run and has not started.
 */
internal fun JobRecord.started(now: Instant): JobRecord =
    if (attempt == 0 && nextFireAt?.isAfter(now) != true) copy(lastFireAt = nextFireAt) else this

/** The row after its owner stops running it: WAITING, or PAUSED if that was requested; no owner or lease. */
internal fun JobRecord.released(now: Instant): JobRecord = started(now).copy(
    status = if (pauseRequested) JobStatus.PAUSED else JobStatus.WAITING,
    pauseRequested = false,
    owner = null,
    leaseUntil = null,
    version = version + 1,
    updatedAt = now,
)
