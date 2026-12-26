package io.arkitik.travako.store.exposed

import io.arkitik.travako.StoreFailure
import java.io.ByteArrayOutputStream
import java.io.PrintStream
import java.lang.reflect.Proxy
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.SQLException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

private const val PLSQL_ERROR = 6550
private const val GRANT_TEXT = "ORA-06550: line 1, column 7:\nPLS-00201: identifier 'DBMS_LOCK' must be declared"

/** The Oracle fallback without a database: what counts as "no grant", what the WARN shows, and that it is logged. */
internal class SchemaLockOracleTest {
    @Test
    fun `PLS-00201 on DBMS_LOCK is a missing grant and gives no answer`() {
        assertNull(oracleAnswer { throw SQLException(GRANT_TEXT, "42000", PLSQL_ERROR) })
        assertEquals(0, oracleAnswer { 0 })
    }

    @Test
    fun `another compile error of the same code is a StoreFailure with the cause, not a missing grant`() {
        val text = "ORA-06550: line 1, column 40:\nPLS-00306: wrong number of arguments"
        val bad = SQLException(text, "42000", PLSQL_ERROR)
        val failure = assertFailsWith<StoreFailure> { oracleAnswer { throw bad } }
        assertSame(bad, failure.cause)
        assertFalse(isMissingGrant(bad))
    }

    @Test
    fun `PLS-00201 naming another identifier, and another error code, are not a missing grant`() {
        assertFalse(isMissingGrant(SQLException("PLS-00201: identifier 'FOO' must be declared", "42000", PLSQL_ERROR)))
        assertFalse(isMissingGrant(SQLException(GRANT_TEXT, "42000", 1017)))
        assertFailsWith<StoreFailure> { oracleAnswer { throw SQLException(GRANT_TEXT, "42000", 1017) } }
    }

    @Test
    fun `the URL in the log has no credentials and no parameters`() {
        val cases = mapOf(
            "jdbc:oracle:thin:scott/tiger@//db:1521/XEPDB1" to "jdbc:oracle:thin:@//db:1521/XEPDB1",
            "jdbc:oracle:thin:scott/p@ss/word@db:1521:XE" to "jdbc:oracle:thin:@db:1521:XE",
            "jdbc:oracle:thin:@//db:1521/XEPDB1" to "jdbc:oracle:thin:@//db:1521/XEPDB1",
            "jdbc:postgresql://db/app?user=bob&password=secret" to "jdbc:postgresql://db/app",
            "jdbc:postgresql://bob:secret@db/app" to "jdbc:postgresql://db/app",
            "jdbc:h2:mem:t;USER=sa;PASSWORD=secret" to "jdbc:h2:mem:t",
            "jdbc:oracle:oci8:scott/tiger@db" to "jdbc:oracle:oci8:@db",
            "jdbc:oracle:oci:scott/tiger@//db:1521/XE" to "jdbc:oracle:oci:@//db:1521/XE",
            "JDBC:ORACLE:THIN:scott/tiger@db:1521:XE" to "JDBC:ORACLE:THIN:@db:1521:XE",
        )
        cases.forEach { (url, expected) ->
            val masked = maskedUrl(url)
            assertEquals(expected, masked, url)
            assertFalse(listOf("tiger", "secret", "p@ss", "word").any { it in masked }, masked)
        }
        assertEquals("", maskedUrl(null))
    }

    @Test
    fun `the WARN text shows the masked URL and never the credentials of the raw one`() {
        val url = "jdbc:oracle:thin:scott/tiger@//db:1521/XE?password=secret"
        val message = unlockedMessage(connectionWith("SCOTT", url), "travako.schema.travako_job")
        assertTrue("jdbc:oracle:thin:@//db:1521/XE" in message, message)
        assertFalse(listOf("tiger", "secret", "password=").any { it in message }, message)
        assertTrue("'SCOTT'" in message && "unprotected" in message, message)
    }

    private fun connectionWith(user: String, url: String): Connection {
        val loader = javaClass.classLoader
        val meta = Proxy.newProxyInstance(loader, arrayOf(DatabaseMetaData::class.java)) { _, method, _ ->
            when (method.name) {
                "getUserName" -> user
                "getURL" -> url
                else -> error("unexpected call ${method.name}")
            }
        } as DatabaseMetaData
        return Proxy.newProxyInstance(loader, arrayOf(Connection::class.java)) { _, method, _ ->
            if (method.name == "getMetaData") meta else error("unexpected call ${method.name}")
        } as Connection
    }

    @Test
    fun `the default warn reports to the slf4j log at WARN`() {
        val original = System.err
        val captured = ByteArrayOutputStream()
        System.setErr(PrintStream(captured, true))
        try {
            LOG_WARN("schema lock marker 7c1f")
        } finally {
            System.setErr(original)
        }
        val text = captured.toString()
        assertTrue("schema lock marker 7c1f" in text && "WARN" in text, "nothing logged at WARN: $text")
    }
}
