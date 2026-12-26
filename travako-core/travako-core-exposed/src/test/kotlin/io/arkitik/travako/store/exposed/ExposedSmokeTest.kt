package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.jdbc.Database
import org.jetbrains.exposed.v1.jdbc.transactions.transaction
import kotlin.test.Test
import kotlin.test.assertEquals

internal class ExposedSmokeTest {
    @Test
    fun `exposed talks to an in memory h2 database`() {
        val db = Database.connect("jdbc:h2:mem:smoke;DB_CLOSE_DELAY=-1", driver = "org.h2.Driver")
        val one = transaction(db) { exec("SELECT 1") { rs -> rs.next(); rs.getInt(1) } }
        assertEquals(1, one)
    }
}
