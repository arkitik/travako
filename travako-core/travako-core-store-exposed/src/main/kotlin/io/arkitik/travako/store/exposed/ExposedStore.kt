package io.arkitik.travako.store.exposed

import io.arkitik.travako.store.ClaimStore
import io.arkitik.travako.store.JobStore
import io.arkitik.travako.store.MaintenanceStore
import io.arkitik.travako.store.RunnerStore
import io.arkitik.travako.store.StoreClock
import io.arkitik.travako.store.TravakoStore
import javax.sql.DataSource

/**
 * The default [TravakoStore]: jobs and runners in two relational tables, through Exposed. Every operation is its own
 * short transaction, and all times come from the database clock. The roles do the work; this class only assembles them.
 */
public class ExposedStore internal constructor(parts: StoreParts) :
    TravakoStore,
    StoreClock by parts.clock,
    JobStore by parts.jobs,
    ClaimStore by parts.claims,
    RunnerStore by parts.runners,
    MaintenanceStore by parts.maintenance {
    /** Applies the schema mode of [config] first; with `SchemaMode.VALIDATE` a missing table fails here. */
    @JvmOverloads
    public constructor(dataSource: DataSource, config: ExposedStoreConfig = ExposedStoreConfig()) :
            this(StoreParts(dataSource, config))
}
