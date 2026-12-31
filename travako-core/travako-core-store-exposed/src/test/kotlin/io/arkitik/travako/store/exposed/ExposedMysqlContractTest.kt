package io.arkitik.travako.store.exposed

import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.testcontainers.mysql.MySQLContainer
import java.sql.DriverManager

// A shared database keeps its tables between runs: drop them once, so that they are created as this build creates them.
internal val MYSQL = SharedDatabase(Product.MYSQL, slow = true, afterStart = ::dropTables) {
    MySQLContainer("mysql:8.4")
}

private fun dropTables(endpoint: Endpoint) {
    DriverManager.getConnection(endpoint.url, endpoint.user, endpoint.password).use { connection ->
        connection.createStatement().use { it.execute("DROP TABLE IF EXISTS travako_job, travako_runner") }
    }
}

/** The contract suite on MySQL 8.4. */
internal class ExposedMysqlContractTest : ContainerStoreContractTest(MYSQL) {
    @Test
    fun `the database compares text without case, so the name contract proves the column collation`() {
        MYSQL.require()
        MYSQL.dataSource.connection.use { connection ->
            connection.createStatement().executeQuery("SELECT @@collation_database").use {
                it.next()
                assertTrue(it.getString(1).endsWith("_ci"), it.getString(1))
            }
        }
    }
}
