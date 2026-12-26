package io.arkitik.travako.store.exposed

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** The settings of an already running database come from the environment, and only when the URL is set. */
internal class ExternalDatabaseTest {
    @Test
    fun `without a URL there is no external database, whatever else is set`() {
        assertNull(ExternalDatabase.of("ORACLE", emptyMap()))
        val blank = mapOf("TRAVAKO_TEST_ORACLE_USER" to "u", "TRAVAKO_TEST_ORACLE_URL" to " ")
        assertNull(ExternalDatabase.of("ORACLE", blank))
    }

    @Test
    fun `the URL, user, password and administrator password are read for the named database only`() {
        val env = mapOf(
            "TRAVAKO_TEST_MYSQL_URL" to "jdbc:mysql://h/db", "TRAVAKO_TEST_MYSQL_USER" to "u",
            "TRAVAKO_TEST_MYSQL_PASSWORD" to "p", "TRAVAKO_TEST_MYSQL_ADMIN_PASSWORD" to "a",
            "TRAVAKO_TEST_POSTGRES_URL" to "jdbc:postgresql://h/db",
        )
        val mysql = assertNotNull(ExternalDatabase.of("MYSQL", env))
        val read = listOf(mysql.url, mysql.user, mysql.password, mysql.adminPassword)
        assertEquals(listOf("jdbc:mysql://h/db", "u", "p", "a"), read)
        assertNull(assertNotNull(ExternalDatabase.of("POSTGRES", env)).adminPassword)
        assertNull(ExternalDatabase.of("ORACLE", env))
    }
}
