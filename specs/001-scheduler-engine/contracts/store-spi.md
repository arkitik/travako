# Contract: Store SPI (`travako-core-store`) and contract suite (`travako-core-tck`)

Package `io.arkitik.travako.store`. Depends on `travako-protocol` only. Signatures: `docs/design/v4-design.md` section 6.1.

## Role interfaces (17 methods)

| Role               | Methods                                                              | Used by                         |
|--------------------|----------------------------------------------------------------------|---------------------------------|
| `StoreClock`       | `now()`                                                              | every engine class that needs time |
| `RunnerStore`      | `registerRunner`, `heartbeat`, `runningOf`, `deregisterRunner`       | `HeartbeatLoop`, `LeaseSweep`, runtime start and close |
| `MaintenanceStore` | `reclaimExpired`, `purge` (keeps the job keys it is given)           | `LeaseSweep`, `HousekeepingLoop` |
| `JobStore`         | `upsertJob`, `updateSchedule`, `updateParams`, `deleteJob`, `find`, `list`, `setPaused`, `triggerNow`  | `JobAdmin` (facade)             |
| `ClaimStore`       | `claimDue`, `complete`                                               | `PollLoop`, `JobRunner`         |
| `TravakoStore`     | composite of the five, no methods of its own                         | `EngineBuilder`                 |

## Rules and the contract tests that verify them

Rule numbers are those of design section 6.2.

| Rule | Statement (short)                                           | Contract class / test                                   | Spec FR     |
|------|-------------------------------------------------------------|---------------------------------------------------------|-------------|
| 1    | Atomic claim, fence equals new version                      | `ClaimStoreContract`, `ClaimRaceContract` (8 threads, 1,000 jobs) | FR-004, FR-018 |
| 2    | Claimable = waiting, due, handler filter, not excluded      | `ClaimStoreContract` (exact, prefix, exclude cases)     | FR-006      |
| 3    | Fencing: stale `complete`, also of a deleted and re-created job, changes nothing, returns `false`. Any error text is accepted | `ClaimStoreContract`, `RecreatedJobContract`, `CompleteContract` | FR-009      |
| 4    | Scheduled time preserved while running and across retries   | `ClaimStoreContract`, `CompleteContract`                | FR-008      |
| 5    | No overlap                                                  | `ClaimStoreContract`                                    | FR-004      |
| 6    | `nextWakeAt` never later than the true earliest             | `ClaimStoreContract`                                    | SC-005      |
| 7    | `heartbeat` extends running leases; `false` if the runner is unknown. `registerRunner` releases jobs only if the id has a row | `RunnerStoreContract`                                   | FR-008      |
| 8    | `reclaimExpired` idempotent, safe concurrently              | `MaintenanceStoreContract`                              | FR-008      |
| 9    | `now()` is the single clock                                 | `TravakoStoreContract` (clock advance hook)             | FR-007      |
| 10   | `upsertJob` never alters a running job's state (but see 15); `KEEP` mode. A change of a job that is not running raises its version | `JobStoreContract`, `JobStateContract`                                      | FR-012      |
| 11   | Each method atomic on its own                               | `ClaimRaceContract`, `JobStoreContract`                 | FR-018      |
| 12   | `UPDATE_SPEC` replaces only the spec; unknown key is a no-op | `JobSpecUpdateContract`                  | FR-012      |
| 13   | A retry claim carries the fire time of its first try as `scheduledAt` | `CompleteContract`                       | FR-005      |
| 14   | A first try that is interrupted, reclaimed or released with its runner records `last_fire_at = next_fire_at`; a job moved onto its last fire time does not. A rescheduled time that is already due is recorded too | `InterruptedContract` | FR-008 |
| 15   | A schedule changed during a run sets `next_fire_at` (attempt 0); `complete` keeps it (or `now` if passed); `Claim.job.nextFireAt` is the claimed due time | `RescheduleContract` | FR-012 |
| 16   | `updateSchedule` and `updateParams` change only what they name and never create a job, also when raced with `deleteJob` or each other | `JobChangeContract`, `JobChangeRaceContract` | FR-012 |
| 17   | A release (reclaim, deregister, register again) of a job with a pause request makes it `PAUSED`; claim, pause, resume and release clear the request | `PauseReleaseContract` | FR-012 |
| 18   | `list` applies every criterion of the filter, also `dueBefore` and `excludeHandlers`, before the limit | `JobStoreContract` | FR-012 |

## Contract suite usage (FR-019, spec 002 SC-006)

```kotlin
class MyStoreTest : TravakoStoreContract() {
    override fun newStore(clock: MutableClock): TravakoStore = MyStore(/* ... */)
}
```

- One abstract class per role plus the composite `TravakoStoreContract`; a store that implements only some roles may
  extend only those contracts.
- `MutableClock` is the clock hook: a store under test must read time from it (the in-memory store takes a `Clock`; a
  database store maps "advance" to a time offset that its `now()` applies).
- The suite ships as a normal artifact (`travako-core-tck`, JUnit 5 in compile scope) so that other repositories can
  depend on it.
- A fault-injection check in this repository wraps `InMemoryStore` with a deliberately broken claim and asserts that
  `ClaimRaceContract` fails (spec SC-006).

## Not part of this contract

No SQL, no transactions across calls, no connection handling, no schema management; those belong to a concrete store.

Engine behaviour that relies on rule 7: a result the store could not take is kept by `run.Completions` and retried after
every successful heartbeat, because this node keeps extending the lease of the RUNNING row until the result is stored.
The engine therefore never drops or rewrites a Succeeded, Skipped, Released or Interrupted outcome; a Failed outcome whose error
text the store keeps refusing (for example longer than the column) gets a shortened text after `COMPLETE_ATTEMPTS`
(3) refusals counted in beats where the store answered, and is retried for as long as it takes.
