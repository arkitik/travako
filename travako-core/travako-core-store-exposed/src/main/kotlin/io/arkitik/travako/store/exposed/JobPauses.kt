package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.store.StoreClock
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.neq
import org.jetbrains.exposed.v1.core.plus
import org.jetbrains.exposed.v1.jdbc.selectAll
import org.jetbrains.exposed.v1.jdbc.update

private const val PAUSE_ATTEMPTS = 3

/** Pause and resume (store-spi rule 11): each step is one conditional update, so nothing is read then written. */
internal class JobPauses(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val clock: StoreClock,
) {
    /** WAITING and PAUSED switch directly; a RUNNING job records the request, which the end of the run applies. */
    fun setPaused(cluster: String, key: String, paused: Boolean): Boolean {
        val from = if (paused) JobStatus.WAITING else JobStatus.PAUSED
        val to = if (paused) JobStatus.PAUSED else JobStatus.WAITING
        repeat(PAUSE_ATTEMPTS) { _ ->
            if (switch(cluster, key, from, to) || requestPause(cluster, key, paused)) return true
            if (!exists(cluster, key)) return false
        }
        return false
    }

    /** A job that completed between the switch and the request is switched on the next round. */
    private fun exists(cluster: String, key: String): Boolean =
        tx.run { jobs.selectAll().where { at(cluster, key) }.any() }

    private fun switch(cluster: String, key: String, from: JobStatus, to: JobStatus): Boolean = tx.run {
        jobs.update({ at(cluster, key) and (jobs.status eq from.name) }) {
            it[status] = to.name
            it[pauseRequested] = 0.toShort()
            it[version] = version + 1
            it[updatedAt] = clock.now()
        } > 0
    }

    private fun requestPause(cluster: String, key: String, paused: Boolean): Boolean = tx.run {
        val flag: Short = if (paused) 1 else 0
        val running = at(cluster, key) and (jobs.status eq JobStatus.RUNNING.name)
        jobs.update({ running and (jobs.pauseRequested neq flag) }) {
            it[pauseRequested] = flag
            it[updatedAt] = clock.now()
        } > 0
    }

    private fun at(cluster: String, key: String) = (jobs.cluster eq cluster) and (jobs.jobKey eq key)
}
