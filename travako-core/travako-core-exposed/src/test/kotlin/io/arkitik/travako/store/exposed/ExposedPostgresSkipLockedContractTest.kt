package io.arkitik.travako.store.exposed

/** The contract suite and the races on PostgreSQL with the skip-locked claim strategy. */
internal class ExposedPostgresSkipLockedContractTest : ContainerStoreContractTest(POSTGRES, ClaimStrategy.SKIP_LOCKED)
