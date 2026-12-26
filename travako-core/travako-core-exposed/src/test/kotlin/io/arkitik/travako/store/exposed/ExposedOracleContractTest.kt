package io.arkitik.travako.store.exposed

import org.testcontainers.oracle.OracleContainer
import java.sql.DriverManager
import java.util.Properties

/** The extra Oracle user that has no grant on DBMS_LOCK, for the fallback test. */
internal object OracleUsers {
    const val NO_LOCK = "nolock"
}

/**
 * The preparation, as SYS (with the administrator password): the test user may execute `SYS.DBMS_LOCK`, so that schema
 * creation is serialized and the race test really runs with the lock; and a second user, `nolock`, may create tables
 * but has no grant, for the test of the fallback. (Without the grant the store creates without a lock and logs a
 * WARN.) It may run on a database that an earlier or interrupted run used, so `nolock` is dropped first (with
 * whatever it owns) and the grant is idempotent.
 */
private fun prepareOracle(database: Endpoint) {
    val admin = Properties().apply {
        setProperty("user", "sys")
        setProperty("password", database.adminPassword ?: database.password)
        setProperty("internal_logon", "sysdba")
    }
    DriverManager.getConnection(database.url, admin).use { c ->
        c.createStatement().use { st ->
            // ORA-01918 (no such user) is the normal case on a new database.
            runCatching { st.execute("DROP USER ${OracleUsers.NO_LOCK} CASCADE") }
            listOf(
                "GRANT EXECUTE ON SYS.DBMS_LOCK TO ${database.user}",
                "CREATE USER ${OracleUsers.NO_LOCK} IDENTIFIED BY ${OracleUsers.NO_LOCK}",
                "GRANT CREATE SESSION, CREATE TABLE, UNLIMITED TABLESPACE TO ${OracleUsers.NO_LOCK}",
            ).forEach { st.execute(it) }
        }
    }
}

internal val ORACLE = SharedDatabase(Product.ORACLE, slow = true, afterStart = ::prepareOracle) {
    OracleContainer("gvenzl/oracle-free:slim-faststart")
}

/** The contract suite on Oracle Database Free. */
internal class ExposedOracleContractTest : ContainerStoreContractTest(ORACLE)
