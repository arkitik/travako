package io.arkitik.travako.store.exposed

import org.testcontainers.oracle.OracleContainer

internal val ORACLE = SharedDatabase("Oracle", slow = true) { OracleContainer("gvenzl/oracle-free:slim-faststart") }

/** The contract suite on Oracle Database Free. */
internal class ExposedOracleContractTest : ContainerStoreContractTest(ORACLE)
