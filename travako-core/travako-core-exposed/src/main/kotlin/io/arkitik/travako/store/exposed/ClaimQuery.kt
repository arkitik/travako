package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.ClaimRequest
import org.jetbrains.exposed.v1.core.LikePattern
import org.jetbrains.exposed.v1.core.Op
import org.jetbrains.exposed.v1.core.ResultRow
import org.jetbrains.exposed.v1.core.SortOrder
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.isNotNull
import org.jetbrains.exposed.v1.core.like
import org.jetbrains.exposed.v1.core.lessEq
import org.jetbrains.exposed.v1.core.notInList
import org.jetbrains.exposed.v1.core.or
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.time.Instant

/** Step 1 of the claim (design 6.4): the waiting jobs this node may run, earliest first, one more than the limit. */
internal class ClaimQuery(private val jobs: JobTable, private val damaged: DamagedRows) {
    /** Empty when the request names no handler and no prefix. */
    fun candidates(tx: JdbcTransaction, request: ClaimRequest): List<ResultRow> {
        val handlers = handlerFilter(request) ?: return emptyList()
        return with(tx) {
            jobs.selectAll().where { base(request) and handlers and excluded(request) and healthy(request) }
                .orderBy(jobs.nextFireAt to SortOrder.ASC, jobs.jobKey to SortOrder.ASC)
                .limit(maxOf(request.limit, 0) + 1)
                .toList()
        }
    }

    /** The waiting jobs that are due, earliest first, locked and without the ones another node has locked. */
    fun dueLocked(tx: JdbcTransaction, request: ClaimRequest, now: Instant, lock: ForUpdateOption): List<ResultRow> {
        val handlers = handlerFilter(request) ?: return emptyList()
        return with(tx) {
            jobs.selectAll().where { base(request) and handlers and excluded(request) and healthy(request) and
                    (jobs.nextFireAt lessEq now) }
                .orderBy(jobs.nextFireAt to SortOrder.ASC, jobs.jobKey to SortOrder.ASC)
                .limit(maxOf(request.limit, 0))
                .forUpdate(lock)
                .toList()
        }
    }

    /** The earliest fire time of a waiting job of the request that is not one of [taken], if any. */
    fun nextFireAfter(tx: JdbcTransaction, request: ClaimRequest, taken: Collection<String>): Instant? {
        val handlers = handlerFilter(request) ?: return null
        return with(tx) {
            jobs.selectAll().where {
                base(request) and handlers and excluded(request) and healthy(request) and notTaken(taken)
            }.orderBy(jobs.nextFireAt to SortOrder.ASC).limit(1).firstOrNull()?.get(jobs.nextFireAt)
        }
    }

    /** Not one of the rows found damaged lately (see [DamagedRows]). */
    private fun healthy(request: ClaimRequest): Op<Boolean> =
        damaged.keys(request.cluster).let { if (it.isEmpty()) Op.TRUE else jobs.jobKey notInList it }

    private fun notTaken(taken: Collection<String>): Op<Boolean> =
        if (taken.isEmpty()) Op.TRUE else jobs.jobKey notInList taken

    private fun base(request: ClaimRequest): Op<Boolean> =
        (jobs.cluster eq request.cluster) and (jobs.status eq JobStatus.WAITING.name) and jobs.nextFireAt.isNotNull()

    private fun handlerFilter(request: ClaimRequest): Op<Boolean>? {
        val parts = mutableListOf<Op<Boolean>>()
        if (request.handlers.isNotEmpty()) parts += jobs.handler inList request.handlers
        request.handlerPrefixes.forEach { parts += jobs.handler like LikePattern("${escape(it)}%", ESCAPE) }
        return parts.reduceOrNull { left, right -> left or right }
    }

    private fun excluded(request: ClaimRequest): Op<Boolean> =
        if (request.excludeHandlers.isEmpty()) Op.TRUE else jobs.handler notInList request.excludeHandlers

    /** `%` and `_` in a prefix are literal characters, not wildcards. */
    private fun escape(prefix: String): String = prefix.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

    private companion object {
        const val ESCAPE = '\\'
    }
}
