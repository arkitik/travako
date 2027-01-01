# Data Model: Scheduler Engine

**Feature**: [spec.md](./spec.md) | **Plan**: [plan.md](./plan.md) | **Design source**: `docs/design/v4-design.md` sections 5, 6, 8, 9

Entities of this feature are in-memory values. The database columns of the same entities belong to spec 002 and are
listed in design section 9. All instants are UTC `java.time.Instant`.

## Entities

### Schedule (protocol, sealed)

| Variant      | Fields                                      | Validation                                                      | First fire                |
|--------------|---------------------------------------------|-----------------------------------------------------------------|---------------------------|
| `Cron`       | `expression`, `zone` (default UTC)          | six fields, each field valid for its range; zone is a valid id  | next match after now      |
| `FixedRate`  | `period`, `initialDelay` (default zero)     | `period` > 0; `initialDelay` >= 0                               | now + initialDelay        |
| `FixedDelay` | `delay`, `initialDelay` (default zero)      | `delay` > 0; `initialDelay` >= 0                                | now + initialDelay        |
| `Once`       | `at`                                        | none (a past instant means "as soon as possible")               | `at`                      |

### JobSpec (protocol, data carrier)

| Field         | Type               | Default       | Validation (FR-003)                                          |
|---------------|--------------------|---------------|--------------------------------------------------------------|
| `key`         | String             | required      | not blank, at most 190 characters                            |
| `handler`     | String             | required      | not blank, at most 190 characters                            |
| `schedule`    | Schedule           | required      | present; the variant's own validation passes                 |
| `params`      | Map<String,String> | empty         | keys not blank                                               |
| `misfire`     | Misfire            | `FireNow`     | `FireNow` or `Skip`                                          |
| `maxAttempts` | Int                | 1             | at least 1                                                   |
| `backoff`     | Duration           | 30 s          | not negative                                                 |
| `timeout`     | Duration?          | null          | null or positive                                             |

Invalid input raises `InvalidJobSpec` (an `IllegalArgumentException` subtype) whose message names the field.

### JobRecord (core-store, data carrier)

The stored form: `cluster`, the `JobSpec` fields, `status`, `pauseRequested`, `nextFireAt`, `lastFireAt`, `owner`,
`leaseUntil`, `version`, `attempt`, `lastError`, `createdAt`, `updatedAt`. `JobView` (protocol) is the public projection
without `cluster`, lease and timestamps of bookkeeping.

### Claim, Outcome, NextFire (core-store)

- `Claim(job, scheduledAt, fence)`: temporary ownership; `fence` equals the job's `version` after the claim. For a
  retry (`job.attempt > 0`) `scheduledAt` is the fire time of the first try, not the retry time, so the idempotency
  key and the FixedRate grid stay stable across retries.
- `OnConflict` (of `NewJob`): `UPDATE` replaces the spec and, for a job that is not running, takes the new fire time;
  `KEEP` returns the row untouched; `UPDATE_SPEC` replaces the spec only (status, fire time, attempt stay) and does
  nothing for an unknown key.
- `Outcome`: `Succeeded(next)`, `Failed(next, retry, error)`, `Skipped(next)`, `Released`, `Interrupted`. `next` is a
  `NextFire(at)` or null ("no further fire").
- `ClaimRequest` and `ClaimResult` as in design section 6.1.

### RunnerInfo, HeartbeatResult, PurgeResult (core-store)

`RunnerInfo(cluster, runnerId, host, startedAt, version)`; `HeartbeatResult(leasesExtended, runnerKnown)`;
`PurgeResult(jobsPurged, runnersPurged)`.

### JobFilter (protocol)

`JobFilter(status: Set<JobStatus> = empty, handler: String? = null, limit: Int = 1000, dueBefore: Instant? = null,
excludeHandlers: Set<String> = empty)`; the limit counts jobs that pass every other criterion; an empty filter lists all jobs of
the cluster. (Fields chosen in this plan; the design names the type but not its fields.)

## State transitions (job `status`)

```text
[new]     --schedule-->                 WAITING
WAITING   --claimDue-->                 RUNNING   (version + 1, owner, lease_until)
RUNNING   --complete Succeeded(next)--> WAITING   (next_fire_at = next)  or DONE (next = null)
RUNNING   --complete Failed, retry-->   WAITING   (next_fire_at = now + backoff * attempt, attempt + 1)
RUNNING   --complete Failed, final-->   WAITING   (recurring: next regular fire, attempt reset)  or FAILED (Once)
RUNNING   --complete Skipped(next)-->   WAITING
RUNNING   --complete Released-->        WAITING   (unchanged, still due)
RUNNING   --complete Interrupted-->     WAITING   (still due; a first try records last_fire_at = next_fire_at)
RUNNING   --reclaimExpired-->           WAITING   (lease expired; next_fire_at unchanged; a first try records
                                                   last_fire_at = next_fire_at)
RUNNING   --runner released-->          WAITING   (as reclaimExpired)
WAITING   --pause-->  PAUSED --resume--> WAITING
RUNNING   --pause-->  pauseRequested; the next complete leads to PAUSED instead of WAITING
any       --cancel-->                   deleted   (a running task's complete returns false)
DONE/FAILED --purge-->                  deleted
```

## Invariants (checked by the contract suite)

1. At most one owner per job at any instant; `owner` and `leaseUntil` are set only while `RUNNING`.
2. `version` only grows; every claim and every reclaim adds 1.
3. `complete` applies only when `owner`, `version` and `createdAt` still match the claim.
4. `nextFireAt` of a `RUNNING` job keeps the claimed run's due time, unless its schedule was changed during the run;
   `complete` then keeps the new time and sets `WAITING`, whatever the outcome.
5. `upsertJob` never changes status, owner, lease or version of a `RUNNING` job; a changed schedule sets its
   `nextFireAt` and resets `attempt`.
6. `(cluster, key)` is unique.
