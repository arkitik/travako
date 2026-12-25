package io.arkitik.travako.store.exposed

private val PREFIX = Regex("([A-Za-z][A-Za-z0-9_]{0,30})?")

/** What the store does with the schema at startup. The default changes nothing: migration tooling owns the schema. */
public enum class SchemaMode {
    /** Leaves the database structure alone. */
    NONE,

    /** Fails at startup, naming each missing table or column. */
    VALIDATE,

    /**
     * Creates missing tables and indexes, then validates. Several nodes may start at once: creation is serialized
     * by a database lock (PostgreSQL advisory lock, MySQL/MariaDB `GET_LOCK`, Oracle `DBMS_LOCK` when the user may
     * execute it, an in-JVM lock for H2) and a node that cannot get the lock within 30 seconds fails with a
     * `StoreFailure`; nothing is retried. On another database there is no lock and nodes must not create at the same
     * moment. On Oracle without `EXECUTE` on `SYS.DBMS_LOCK` there is no lock either: the store logs a WARN per start
     * saying so (grant it, or create the schema once). For tests and prototypes; production uses Liquibase
     * and [VALIDATE].
     */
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
