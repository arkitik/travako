package io.arkitik.travako.store.exposed

/** The contract suite and the races on MySQL with the skip-locked claim strategy. */
internal class ExposedMysqlSkipLockedContractTest : ContainerStoreContractTest(MYSQL, ClaimStrategy.SKIP_LOCKED)
