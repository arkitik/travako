package io.arkitik.travako.store.exposed

private val PREFIX = Regex("([A-Za-z][A-Za-z0-9_]{0,30})?")

/** What the store does with the schema at startup. The default changes nothing: migration tooling owns the schema. */
public enum class SchemaMode {
    /** Leaves the database structure alone. */
    NONE,

    /** Fails at startup, naming each missing table or column. */
    VALIDATE,

    /** Creates missing tables and indexes; for tests and prototypes only. */
    CREATE,
}

/** How due jobs are claimed. */
public enum class ClaimStrategy {
    /** One conditional update per candidate; works on every database. */
    PORTABLE,

    /** `FOR UPDATE SKIP LOCKED`: faster under contention, only on PostgreSQL, MySQL 8+, MariaDB 10.6+ and Oracle. */
    SKIP_LOCKED,
}

/**
 * Settings of [ExposedStore]. The prefix is put before both table names and must match
 * `[A-Za-z][A-Za-z0-9_]{0,30}`.
 */
public data class ExposedStoreConfig(
    val tablePrefix: String = "",
    val schemaMode: SchemaMode = SchemaMode.NONE,
    val claimStrategy: ClaimStrategy = ClaimStrategy.PORTABLE,
) {
    init {
        require(PREFIX.matches(tablePrefix)) {
            "table prefix '$tablePrefix' is not allowed: use a letter followed by up to 30 letters, digits or '_'"
        }
    }
}
