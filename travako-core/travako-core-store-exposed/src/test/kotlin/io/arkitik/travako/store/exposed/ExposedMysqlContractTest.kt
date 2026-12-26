package io.arkitik.travako.store.exposed

import org.testcontainers.mysql.MySQLContainer

internal val MYSQL = SharedDatabase(Product.MYSQL, slow = true) { MySQLContainer("mysql:8.4") }

/** The contract suite on MySQL 8.4. */
internal class ExposedMysqlContractTest : ContainerStoreContractTest(MYSQL)
