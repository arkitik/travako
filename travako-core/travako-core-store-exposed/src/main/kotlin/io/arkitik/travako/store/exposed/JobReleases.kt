package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

/**
 * Puts the matching jobs back to WAITING without owner or lease and grows their version; returns how many. A first try
 * is first marked as started (see `Outcome.Interrupted`); both updates run in the caller's transaction.
 */
internal fun JobTable.release(where: Op<Boolean>, now: Instant): Int {
    // A next fire after now was set by a reschedule during the run and has not started. A rescheduled time that is
    // already due cannot be told apart from the claimed one, so it is marked too: the job then runs rather than skips.
    update({ where and (attempt eq 0) and (nextFireAt lessEq now) }) { it[lastFireAt] = nextFireAt }
    return update({ where }) {
        it[status] = JobStatus.WAITING.name
        it[owner] = null
        it[leaseUntil] = null
        it[version] = version + 1
        it[updatedAt] = now
    }
}
