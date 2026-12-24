package io.arkitik.travako.store.exposed

/** The contract suite and the races on Oracle with the skip-locked claim strategy. */
internal class ExposedOracleSkipLockedContractTest : ContainerStoreContractTest(ORACLE, ClaimStrategy.SKIP_LOCKED)
