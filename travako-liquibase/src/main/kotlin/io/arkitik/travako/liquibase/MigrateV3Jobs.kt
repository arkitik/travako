package io.arkitik.travako.liquibase

import liquibase.change.CheckSum
import liquibase.change.custom.CustomChangeChecksum
import liquibase.change.custom.CustomTaskChange
import liquibase.database.Database
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.CustomChangeException
import liquibase.exception.ValidationErrors
import liquibase.resource.ResourceAccessor
import java.time.Instant

/**
 * Liquibase custom change `v4.0.0-migrate-v3-jobs`: copies the v3 jobs and their params into `travako_job` in batches
 * (spec 004). Public only because Liquibase loads it by class name; its inputs are the four parameters of the change
 * set (`tablePrefix`, `zone`, `batchSize`, `reportFile`), see `contracts/migration.md`.
 */
public class MigrateV3Jobs : CustomTaskChange, CustomChangeChecksum {
    private var prefixText: String? = null
    private var zoneText: String? = null
    private var batchText: String? = null
    private var reportText: String? = null

    public fun setTablePrefix(value: String?) {
        prefixText = value
    }

    public fun setZone(value: String?) {
        zoneText = value
    }

    public fun setBatchSize(value: String?) {
        batchText = value
    }

    public fun setReportFile(value: String?) {
        reportText = value
    }

    // Every failure of the run reaches Liquibase as its own exception type, with the cause kept and a clear message.
    @Suppress("TooGenericExceptionCaught")
    override fun execute(database: Database) {
        val connection = (database.connection as JdbcConnection).underlyingConnection
        try {
            val settings = MigrationSettings.parse(prefixText, zoneText, batchText, reportText)
            runAndPublish(MigrationRun(connection, settings, Instant.now()), ReportPublisher(settings.reportFile))
        } catch (e: Exception) {
            throw CustomChangeException(describeFailure(e), e)
        }
    }

    /**
     * The checksum does not depend on the parameters. The default one is made of them, so that a later run with another
     * zone, batch size or report file (or none) would fail validation after the migration succeeded.
     */
    override fun generateChecksum(): CheckSum = CheckSum.compute("travako v4.0.0 migrate-v3-jobs")

    override fun getConfirmationMessage(): String = "Travako: the v3 jobs were migrated"

    override fun setUp() {
        // Nothing to prepare: the parameters are read when the change runs.
    }

    override fun setFileOpener(resourceAccessor: ResourceAccessor) {
        // No resource is read.
    }

    override fun validate(database: Database): ValidationErrors {
        val errors = ValidationErrors()
        try {
            MigrationSettings.parse(prefixText, zoneText, batchText, reportText)
        } catch (e: IllegalArgumentException) {
            errors.addError(e.message.orEmpty())
        }
        return errors
    }
}
