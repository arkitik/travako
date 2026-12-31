package io.arkitik.travako.store.exposed

import org.jetbrains.exposed.v1.core.vendors.H2Dialect
import org.jetbrains.exposed.v1.core.vendors.MariaDBDialect
import org.jetbrains.exposed.v1.core.vendors.MysqlDialect
import org.jetbrains.exposed.v1.core.vendors.OracleDialect
import org.jetbrains.exposed.v1.core.vendors.PostgreSQLDialect
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

internal class NameColumnTypeTest {
    @Test
    fun `MySQL and MariaDB get a binary collation that does not pad`() {
        assertEquals(" CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin", nameCollation(MysqlDialect()))
        assertEquals(" CHARACTER SET utf8mb4 COLLATE utf8mb4_nopad_bin", nameCollation(MariaDBDialect()))
    }

    @Test
    fun `databases that compare exactly by default get none`() {
        listOf(H2Dialect(), PostgreSQLDialect(), OracleDialect()).forEach { assertEquals("", nameCollation(it)) }
    }
}
