package io.arkitik.travako.store.exposed

import io.arkitik.travako.JobStatus
import io.arkitik.travako.StoreFailure
import io.arkitik.travako.store.ClaimRequest
import io.arkitik.travako.store.JobRecord
import org.jetbrains.exposed.v1.core.and
import org.jetbrains.exposed.v1.core.eq
import org.jetbrains.exposed.v1.core.inList
import org.jetbrains.exposed.v1.core.vendors.ForUpdateOption
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.core.vendors.OracleDialect
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.jetbrains.exposed.v1.core.vendors.currentDialect
import org.jetbrains.exposed.v1.jdbc.JdbcTransaction
import org.jetbrains.exposed.v1.jdbc.selectAll
import java.sql.Connection
import java.time.Instant

private const val ORACLE_MINIMUM = 23
private const val MYSQL_MINIMUM = 8
private const val READ_ATTEMPTS = 10

/**
 * The optional claim of [ClaimStrategy.SKIP_LOCKED]: one transaction selects the due jobs with
 * `FOR UPDATE SKIP LOCKED` and updates them, so nodes never wait for or repeat each other's candidates.
 */
internal class SkipLockedWinner(
    private val tx: Transactions,
    private val jobs: JobTable,
    private val mapper: JobRowMapper,
    private val query: ClaimQuery,
) : ClaimWinner {
    /** Fails with a clear message when the database of this transaction cannot skip locked rows. */
    fun requireSupport() = tx.run {
        lockOption()
        requireVersion()
    }

    /**
     * Oracle before 23ai rejects `FOR UPDATE` with a row limit (ORA-02014) and MySQL before 8 has no `SKIP LOCKED`;
     * both fail here, at the start, and not on the first claim. MariaDB 10.6 and PostgreSQL 9.5 are not checked.
     */
    private fun JdbcTransaction.requireVersion() {
        val meta = (connection.connection as Connection).metaData
        val major = meta.databaseMajorVersion
        val tooOld = when (currentDialect) {
            is OracleDialect -> major < ORACLE_MINIMUM
            is MysqlDialect -> !meta.databaseProductName.contains("MariaDB", ignoreCase = true) && major < MYSQL_MINIMUM
            else -> false
        }
        if (tooOld) {
            throw StoreFailure(
                "the claim strategy SKIP_LOCKED needs Oracle 23ai or MySQL 8, but this is " +
                    "${meta.databaseProductName} ${meta.databaseProductVersion}; use PORTABLE",
            )
        }
    }

    /**
     * If the transaction fails, the jobs this very call selected (and locked, so no other claim could take them) are
     * read again, once: those that are RUNNING for this runner at the version after the one this call read were won
     * by a commit whose reply was lost, and are returned (as they were before the update). A job that another call
     * of the same runner won is not among them, since it is not one of this call's rows at the version read.
     * Otherwise the failure goes on.
     */
    override fun win(request: ClaimRequest, now: Instant): Won {
        val selected = mutableMapOf<String, Long>()
        return try {
            claim(request, now, selected)
        } catch (e: StoreFailure) {
            recovered(request, selected) ?: throw e
        }
    }

    private fun recovered(request: ClaimRequest, selected: Map<String, Long>): Won? = try {
        val rows = if (selected.isEmpty()) emptyList() else ownRows(request, selected)
        if (rows.isEmpty()) null else Won(rows.map { it.beforeClaim() }, null)
    } catch (_: StoreFailure) {
        null
    }

    private fun ownRows(request: ClaimRequest, selected: Map<String, Long>): List<JobRecord> = tx.run {
        jobs.selectAll().where {
            (jobs.cluster eq request.cluster) and (jobs.jobKey inList selected.keys) and
                (jobs.status eq JobStatus.RUNNING.name) and (jobs.owner eq request.runnerId)
        }.mapNotNull { mapper.recordOrNull(it) }.filter { selected[it.spec.key]?.plus(1) == it.version }
    }

    private fun JobRecord.beforeClaim() =
        copy(status = JobStatus.WAITING, owner = null, leaseUntil = null, version = version - 1)

    private fun claim(request: ClaimRequest, now: Instant, selected: MutableMap<String, Long>): Won = tx.run {
        val rows = dueRows(request, now)
        val keys = rows.map { it.spec.key }
        rows.forEach { selected[it.spec.key] = it.version }
        // Every read comes before the update, so the update is the last statement of the transaction.
        val next = query.nextFireAfter(this, request, keys)
        if (keys.isNotEmpty()) {
            markRunning(jobs, (jobs.cluster eq request.cluster) and (jobs.jobKey inList keys), request, now)
        }
        Won(rows, next)
    }

    /** Damaged rows are quarantined as they are met, so the read is repeated and they do not fill the window. */
    private fun JdbcTransaction.dueRows(request: ClaimRequest, now: Instant): List<JobRecord> {
        var records = emptyList<JobRecord>()
        repeat(READ_ATTEMPTS) { _ ->
            val raw = query.dueLocked(this, request, now, lockOption())
            records = raw.mapNotNull { mapper.recordOrNull(it) }
            if (records.size == raw.size) return records
        }
        return records
    }

    private fun JdbcTransaction.lockOption(): ForUpdateOption = when (currentDialect) {
        is PostgreSQLDialect -> ForUpdateOption.PostgreSQL.ForUpdate(ForUpdateOption.PostgreSQL.MODE.SKIP_LOCKED)
        is MysqlDialect -> ForUpdateOption.MySQL.ForUpdate(ForUpdateOption.MySQL.MODE.SKIP_LOCKED)
        is OracleDialect -> ForUpdateOption.Oracle.ForUpdateSkipLocked
        else -> throw StoreFailure(
            "the claim strategy SKIP_LOCKED is not supported on ${currentDialect.name}; " +
                "use PORTABLE, or PostgreSQL, MySQL 8, MariaDB 10.6 or Oracle",
        )
    }
}
