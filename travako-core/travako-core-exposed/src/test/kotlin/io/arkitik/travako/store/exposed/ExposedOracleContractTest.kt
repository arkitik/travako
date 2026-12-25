package io.arkitik.travako.store.exposed

import org.testcontainers.containers.JdbcDatabaseContainer
import org.testcontainers.oracle.OracleContainer
import java.sql.DriverManager
import java.util.Properties

/** The extra Oracle user that has no grant on DBMS_LOCK, for the fallback test. */
internal object OracleUsers {
    const val NO_LOCK = "nolock"
}

/**
 * The container init, as SYS: the test user may execute `SYS.DBMS_LOCK`, so that schema creation is serialized and the
 * race test really runs with the lock; and a second user, `nolock`, may create tables but has no grant, for the test of
 * the fallback. (Without the grant the store creates without a lock and logs a WARN.)
 */
private fun prepareOracle(container: JdbcDatabaseContainer<*>) {
    val admin = Properties().apply {
        setProperty("user", "sys")
        setProperty("password", container.password)
        setProperty("internal_logon", "sysdba")
    }
    DriverManager.getConnection(container.jdbcUrl, admin).use { c ->
        c.createStatement().use { st ->
            listOf(
                "GRANT EXECUTE ON SYS.DBMS_LOCK TO ${container.username}",
                "CREATE USER ${OracleUsers.NO_LOCK} IDENTIFIED BY ${OracleUsers.NO_LOCK}",
                "GRANT CREATE SESSION, CREATE TABLE, UNLIMITED TABLESPACE TO ${OracleUsers.NO_LOCK}",
            ).forEach { st.execute(it) }
        }
    }
}

internal val ORACLE = SharedDatabase("Oracle", slow = true, afterStart = ::prepareOracle) {
    OracleContainer("gvenzl/oracle-free:slim-faststart")
}

/** The contract suite on Oracle Database Free. */
internal class ExposedOracleContractTest : ContainerStoreContractTest(ORACLE)
