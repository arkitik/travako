package io.arkitik.travako.liquibase

import org.junit.jupiter.api.AfterEach

/** The databases a test opened, closed after it; every test starts from an empty database. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class MigrationBase(private val target: MigrationTarget) {
    private val opened = mutableListOf<TestDatabase>()

    protected val dialect: String get() = target.dialect

    protected fun database(): TestDatabase = target.fresh().also { opened += it }

    /** An empty database with the v3.0.3 tables created (with [serverKey]: only the job tables, with `server_key`). */
    protected fun v3Database(prefix: String = "", serverKey: Boolean = false): TestDatabase = database().also {
        V3Schema.create(it.connection(), target.dialect, prefix, serverKey)
    }

    @AfterEach
    fun cleanUp() {
        opened.forEach { it.close() }
        opened.clear()
    }
}
