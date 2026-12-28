package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.exception.CustomPreconditionFailedException
import liquibase.precondition.CustomPrecondition

private val JOB_COLUMNS = listOf(
    "uuid", "job_key", "job_class_name", "job_status", "job_trigger", "job_trigger_type",
    "single_run", "last_running_time", "next_execution_time", "creation_date",
)
private val PARAM_COLUMNS = listOf("job_uuid", "field_key", "field_value")
private val SERVER_COLUMNS = listOf("uuid", "server_key")

/**
 * Liquibase precondition run before any v4 table is created (so a refusal changes nothing): a v3 job table must be in
 * a layout the migration reads (the released server table, or the server-key column) with the columns it needs, and,
 * when it has jobs, `travako.zone` must be a valid zone id (spec 004 FR-003, research R3, R5). When no v3 job table
 * matches the prefix, the run is refused if a zone or a prefix is set (the operator expects jobs to be found), unless
 * `travako.new-install` is `true`. Public only because Liquibase loads it by class name.
 */
public class ZoneAndLayoutCheck : CustomPrecondition {
    private var prefixText: String? = null
    private var zoneText: String? = null
    private var newInstallText: String? = null

    public fun setTablePrefix(value: String?) {
        prefixText = value
    }

    public fun setZone(value: String?) {
        zoneText = value
    }

    public fun setNewInstall(value: String?) {
        newInstallText = value
    }

    override fun check(database: Database) {
        val settings = try {
            MigrationSettings(prefix = prefixText.orEmpty().trim(), zone = MigrationSettings.parseZone(zoneText))
        } catch (e: IllegalArgumentException) {
            throw CustomPreconditionFailedException(e.message.orEmpty(), e)
        }
        refusal(database, settings)?.let { throw CustomPreconditionFailedException(it) }
    }

    /** Why this database cannot be migrated, or null when it can (or is a new install). */
    private fun refusal(database: Database, settings: MigrationSettings): String? {
        val tables = settings.tables
        val inspector = V3Inspector(database)
        if (!inspector.tableExists(tables.v3Jobs)) return notFound(inspector, settings, tables)
        return missing(inspector, tables)
            ?: ZONE_REQUIRED.takeIf { settings.zone == null && inspector.hasRows(tables.v3Jobs) }
    }

    /**
     * No v3 job table has the configured prefix. If one exists under another prefix the run stops, whatever else is
     * set (migrating nothing from a database that has jobs is the one result that cannot be noticed); otherwise it
     * stops only when a zone or a prefix says that jobs were expected.
     */
    private fun notFound(inspector: V3Inspector, settings: MigrationSettings, tables: TableNames): String? {
        val others = inspector.tablesEndingWith(Refusals.JOB_TABLE)
        if (others.isNotEmpty()) return Refusals.otherPrefix(tables.v3Jobs, others)
        val expectsJobs = settings.zone != null || settings.prefix.isNotEmpty()
        if (!expectsJobs || newInstallText?.trim().equals("true", ignoreCase = true)) return null
        return Refusals.noV3Table(tables.v3Jobs, tables.v3Params, settings.prefix)
    }

    /** The refusal for a v3 layout that cannot be read, or null when it can. */
    private fun missing(inspector: V3Inspector, tables: TableNames): String? {
        val layout = V3Layout.of { inspector.columnExists(tables.v3Jobs, it) } ?: return NOT_V3
        val servers = tables.v3Servers.takeIf { layout == V3Layout.SERVER_TABLE }
            ?.let { inspector.columnsMissing(it, SERVER_COLUMNS) }.orEmpty()
        val absent = inspector.columnsMissing(tables.v3Jobs, JOB_COLUMNS) +
                inspector.columnsMissing(tables.v3Params, PARAM_COLUMNS) + servers
        if (absent.isEmpty()) return null
        return "the v3 tables lack ${absent.joinToString()}; Travako cannot read them"
    }

    private companion object {
        const val NOT_V3 = "the v3 job table has neither a server_uuid nor a server_key column, so it is not a " +
                "Travako v3 job table"
    }
}
