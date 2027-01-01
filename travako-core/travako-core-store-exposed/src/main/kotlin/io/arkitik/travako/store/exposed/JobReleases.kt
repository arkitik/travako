package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.case
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.core.stringLiteral
import org.jetbrains.exposed.v1.jdbc.select
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

/** Oracle takes at most 1,000 values in one IN list. */
internal const val IN_LIST_LIMIT = 1000

/** A job that [runnerId] is running. It names no cluster, so that an update by id can repeat it (see [idsWhere]). */
internal fun JobTable.heldBy(runnerId: String): Op<Boolean> =
    (status eq JobStatus.RUNNING.name) and (owner eq runnerId)

/**
 * The ids of the rows [selector] matches, read without locks, in primary key order and in lists an `IN` takes. Updates
 * of several rows then name them by id: a search through a secondary index locks that index before the row, the other
 * way round from a claim or a completion, and MySQL answers with a deadlock. The caller repeats in its update whatever
 * must still hold, since a row may have changed since this read.
 */
internal fun JobTable.idsWhere(selector: Op<Boolean>): List<List<String>> =
    select(id).where { selector }.map { it[id] }.sorted().chunked(IN_LIST_LIMIT)

/**
 * Takes the jobs that [selector] finds and [guard] still holds for from their runner: back to WAITING, or to PAUSED if
 * a pause was requested, without owner or lease and with a grown version; returns how many. A first try is first
 * marked as started (see `Outcome.Interrupted`); all of it runs in the caller's transaction.
 */
internal fun JobTable.release(selector: Op<Boolean>, guard: Op<Boolean>, now: Instant): Int =
    idsWhere(selector).sumOf { ids ->
        val where = guard and (id inList ids)
        // A next fire after now was set by a reschedule during the run and has not started. A rescheduled time that is
        // already due cannot be told apart from the claimed one, so it is marked too: the job then runs, not skips.
        update({ where and (attempt eq 0) and (nextFireAt lessEq now) }) { it[lastFireAt] = nextFireAt }
        update({ where }) {
            // Before the request is cleared: MySQL assigns from left to right, so the CASE would no longer see it.
            it[status] = case().When(pauseRequested eq 1.toShort(), stringLiteral(JobStatus.PAUSED.name))
                .Else(stringLiteral(JobStatus.WAITING.name))
            it[pauseRequested] = 0.toShort()
            it[owner] = null
            it[leaseUntil] = null
            it[version] = version + 1
            it[updatedAt] = now
        }
    }
