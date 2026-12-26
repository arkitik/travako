package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

/** Puts the matching jobs back to WAITING without owner or lease and grows their version; returns how many. */
internal fun JobTable.release(where: Op<Boolean>, now: Instant): Int = update({ where }) {
    it[status] = JobStatus.WAITING.name
    it[owner] = null
    it[leaseUntil] = null
    it[version] = version + 1
    it[updatedAt] = now
}
