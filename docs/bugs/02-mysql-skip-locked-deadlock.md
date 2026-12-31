# MySQL: skip-locked claims deadlock

- **Severity:** High for `skip-locked` users (the default claim had its own deadlock, see [16](16-mysql-default-claim-deadlock.md))
- **Status:** Resolved: option removed (build passed in QC 010). The skip-locked claim and its setting no longer exist (owner decision 2026-12-26); nothing was built or run.

## What happens

Two racing claims deadlock and one claim fails. The MySQL race test therefore fails at random, so the build is not reliably green.

## How to reproduce

Run `ExposedMysqlSkipLockedContractTest.every due job is claimed exactly once by eight racing callers` about 30 times on MySQL 8.4.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/SkipLockedWinner.kt` (`claim`) and `ClaimWinner.kt:27` (`markRunning`). MySQL's deadlock record shows two claim updates cycling between the `travako_job_lease` and `travako_job_key` indexes.

## Stack trace

Excerpt recorded by QC (the full trace was not kept):

```
io.arkitik.travako.StoreFailure: the database call failed
  at store.exposed.Transactions.run(Transactions.kt:22)
  at store.exposed.SkipLockedWinner.claim(SkipLockedWinner.kt:93)
  at store.exposed.SkipLockedWinner.win(SkipLockedWinner.kt:70)
  at store.exposed.ExposedClaimStore.claimDue(ExposedClaimStore.kt:33)
Caused by: ExposedSQLException / MySQLTransactionRollbackException: Deadlock found when trying to get lock
  at store.exposed.ClaimWinnerKt.markRunning(ClaimWinner.kt:27)
  at store.exposed.SkipLockedWinner.claim$lambda$0(SkipLockedWinner.kt:100)
```

## Suggested fix

Lock only the rows taken (check the plan with EXPLAIN) and update by primary key. `READ COMMITTED` was tried and made no difference (4 of 60).
