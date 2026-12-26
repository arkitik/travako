package io.arkitik.travako.liquibase

import liquibase.database.Database
import liquibase.database.DatabaseFactory
import liquibase.database.jvm.JdbcConnection
import liquibase.exception.CustomPreconditionFailedException
import kotlin.test.AfterTest
import kotlin.test.assertFailsWith

/** The precondition on H2, called as Liquibase calls it: a refusal is a failed precondition with a message. */
// Abstract so that JUnit runs only the per-database subclasses.
@Suppress("AbstractClassCanBeConcreteClass")
internal abstract class CheckBase {
    protected val db = H2Target.fresh()

    @AfterTest
    fun cleanUp() = db.close()

    private fun database(): Database =
        DatabaseFactory.getInstance().findCorrectDatabaseImplementation(JdbcConnection(db.connection()))

    protected fun check(zone: String?, prefix: String = "", newInstall: String? = null) {
        ZoneAndLayoutCheck().also {
            it.setTablePrefix(prefix)
            it.setZone(zone)
            it.setNewInstall(newInstall)
        }.check(database())
    }

    protected fun refusal(zone: String?, prefix: String = "", newInstall: String? = null): String =
        assertFailsWith<CustomPreconditionFailedException> { check(zone, prefix, newInstall) }.message.orEmpty()
}
