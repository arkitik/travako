package io.arkitik.travako.store.exposed

import org.testcontainers.postgresql.PostgreSQLContainer

internal val POSTGRES = SharedDatabase(Product.POSTGRESQL, slow = false) {
    PostgreSQLContainer("postgres:16-alpine")
}

/** The contract suite on PostgreSQL 16. */
internal class ExposedPostgresContractTest : ContainerStoreContractTest(POSTGRES)
