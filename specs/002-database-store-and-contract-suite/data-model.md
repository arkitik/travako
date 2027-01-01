# Data Model: Database Store and Contract Suite

**Feature**: [spec.md](./spec.md) | **Design source**: `docs/design/v4-design.md` section 9

Stored form of the records of spec 001 (`JobRecord`, `RunnerInfo`). No new store operation and no new record.

## travako_job (prefix applies)

| Column                     | Type                 | Maps to                                                           |
|----------------------------|----------------------|-------------------------------------------------------------------|
| `id`                       | `VARCHAR(36)` PK     | generated UUID, never exposed                                     |
| `cluster_name`, `job_key`  | `VARCHAR(100/190)`   | `JobRecord.cluster`, `JobSpec.key`; `UNIQUE (cluster_name, job_key)` (`cluster` is reserved on Oracle) |
| `handler`                  | `VARCHAR(190)`       | `JobSpec.handler`                                                 |
| `schedule_type`, `schedule_expr`, `schedule_zone`, `initial_delay_ms` | see design 9.1 | `JobSpec.schedule` through `ScheduleColumns` |
| `status`                   | `VARCHAR(16)`        | `JobStatus`                                                       |
| `pause_requested`          | `SMALLINT`           | `JobRecord.pauseRequested`                                        |
| `next_fire_at`, `last_fire_at`, `lease_until` | `BIGINT` (epoch ms)| `nextFireAt`, `lastFireAt`, `leaseUntil`                  |
| `owner`                    | `VARCHAR(190)`       | `JobRecord.owner`                                                 |
| `version`                  | `BIGINT`             | fence, +1 per claim, reclaim, and per write that changes the fire time or status of a WAITING row |
| `attempt`, `max_attempts`  | `INT`                | `JobRecord.attempt`, `JobSpec.maxAttempts`                        |
| `backoff_ms`, `timeout_ms` | `BIGINT`             | `JobSpec.backoff`, `JobSpec.timeout`                              |
| `misfire_policy`           | `VARCHAR(16)`        | `JobSpec.misfire`                                                 |
| `params`                   | `CLOB`/`TEXT`        | flat JSON object of strings, at most 65,535 bytes in UTF-8         |
| `last_error`               | `VARCHAR(1000)`      | `JobRecord.lastError`, trimmed on write                           |
| `created_at`, `updated_at` | `BIGINT` (epoch ms)| `createdAt`, `updatedAt`                                          |

Indexes: `(cluster_name, status, next_fire_at)` only, besides the primary key and the unique job key. Reclaim, lease
renewal and release filter by cluster and `RUNNING` and use its prefix; `lease_until` and `owner` are not indexed.

## travako_runner

`cluster_name`, `runner_id` (primary key), `host`, `runner_state` (`UP`/`DOWN`), `started_at`, `last_heartbeat`, `version`: the
fields of `RunnerInfo` plus `state` and `last_heartbeat`.

## State transitions (complete)

`CompletedJob` of core-store, shared by every store, as in spec 001 `data-model.md`: Succeeded with next gives WAITING (attempt 0),
without next DONE; Failed with next and retry gives WAITING and `attempt + 1`, with next and no retry WAITING and
attempt 0, without next FAILED; Skipped like Succeeded (no `lastFireAt` change); Released gives WAITING unchanged; a
pending pause request turns a resulting WAITING into PAUSED and is cleared. Every transition is applied only while the
row has the claim's owner, version and `created_at` and status RUNNING.

## Validation rules

- Table prefix: `[A-Za-z][A-Za-z0-9_]{0,30}` or empty.
- Params text over 65,535 UTF-8 bytes (the size of a MySQL `TEXT`): rejected on write. Error text over 1000 characters: trimmed on write.
- A stored schedule or params value that cannot be read: `StoreFailure` for `find`; skipped and logged by `list` and
  `claimDue`.

## Notes

- **Times are epoch milliseconds.** The sub-millisecond part of an `Instant` is truncated on write (a stored and read
  back `Instant` equals the written one truncated to milliseconds).
- **Indexes and purge.** `purge` filters by `cluster`, `status` (DONE, FAILED) and `updated_at`. The index
  `<prefix>travako_job_due (cluster, status, next_fire_at)` narrows the scan to the finished rows of the cluster, which
  are exactly the rows purge removes once old, so the scan stays as small as the retention window. An index on
  `updated_at` would add a write to every state change for no gain; it is not created.
- **Identifier length.** The longest name is `<prefix>travako_runner_pk` (prefix up to 31 characters plus 17).
  PostgreSQL (63) and MySQL (64) accept it; Oracle accepts it from 12.2 (128). With a prefix longer than 12 characters,
  Oracle 12.1 and older cannot be used; the tested Oracle is 23ai (Free).

## Damaged rows

A job row that cannot be read is quarantined. Declaring the job again repairs it by status: RUNNING and PAUSED rows
keep `status`, `owner`, `lease_until` and `version` and get their spec columns only; WAITING, DONE and FAILED rows are
restarted as WAITING (`attempt` 0, `last_error` and `last_fire_at` cleared, `version` + 1) by `UPDATE` and `KEEP`.

A row whose `status` holds a value that is not one of the five statuses cannot be repaired by any upsert mode: every
upsert throws a `StoreFailure` that names the job, and the state, owner, lease and version are left as they are. An
operator must fix the row by hand.

**Schema creation (`SchemaMode.CREATE`).** Creating the two tables is serialized between nodes by a database lock named
after the table prefix, then validated. Where no lock can be taken (a database other than H2, PostgreSQL, MySQL/MariaDB
and Oracle, or an Oracle user without `EXECUTE ON SYS.DBMS_LOCK`) the tables are created without one: on Oracle the store
logs a WARN saying that concurrent first starts are then unprotected (owner decision 6).
