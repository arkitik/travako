# MySQL: claim, complete and heartbeat deadlock

- **Severity:** High on MySQL
- **Status:** Fixed (2026-12-31). The updates of normal operation name their rows by primary key (design 6.4);
  `LockOrderScenarios` and `UpdateShapeScenarios` cover it.

## What happens

Under load, `claimDue`, `complete` and sometimes `heartbeat` fail with "Deadlock found when trying to get lock". The
default claim is affected, not only the removed `skip-locked` of bug 02. PostgreSQL and Oracle showed no such error.

## How to reproduce

`MysqlLockOrderScenarios` on the store as it was before the fix: a third connection holds one row, two calls queue
behind it, and MySQL 8.4 rolls one of them back.

## Cause

The updates found their rows through secondary indexes, so two transactions locked a row and its index entries in
opposite order: claim against claim through `travako_job_due`, and complete against heartbeat or reclaim.

## Depends on the index drop

In a three-node stress run of about 90 seconds on MySQL, the fixed store had no deadlock in 4 of 4 runs without the
indexes `travako_job_lease` and `travako_job_owner`, and one `heartbeat` deadlock in 4 runs with them. The likely cause
is that MySQL can still find the heartbeat's rows through `travako_job_owner`.

## Not covered

Pause, upsert, "trigger now", delete and purge still find their rows through secondary indexes. No deadlock of theirs
was reproduced.
