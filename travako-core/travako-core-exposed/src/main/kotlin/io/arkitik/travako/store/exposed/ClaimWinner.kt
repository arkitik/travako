package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.update
import java.time.Instant

/** The jobs a claim took, as they were read, and the earliest fire time of a job it left (null if there is none). */
internal data class Won(val rows: List<JobRecord>, val nextWake: Instant?)

/** Step 1 to 3 of the claim (design 6.4): the way the jobs are chosen and taken is the [ClaimStrategy]. */
internal interface ClaimWinner {
    fun win(request: ClaimRequest, now: Instant): Won
}

/** Makes the job RUNNING for the runner of [request], for the rows [where] matches; the number of rows changed. */
internal fun JdbcTransaction.markRunning(
    jobs: JobTable,
    where: Op<Boolean>,
    request: ClaimRequest,
    now: Instant,
): Int =
    jobs.update({ where }) {
        it[status] = JobStatus.RUNNING.name
        it[owner] = request.runnerId
        it[leaseUntil] = now.plus(request.leaseDuration)
        it[version] = version + 1
        it[updatedAt] = now
    }
