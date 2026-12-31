# Contract: `JobStore` additions

Breaking for custom stores (two new abstract methods). The public `Travako` API does not change.

```kotlin
/** Changes the schedule of an existing job and nothing else in its spec. False when there is no such job. */
public fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean

/** Replaces the params of an existing job and nothing else. False when there is no such job. */
public fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean
```

## Rules the contract suite checks

1. Neither creates a row.
2. `updateSchedule` leaves handler, params and policies; `updateParams` leaves schedule, status and fire time.
3. State changes follow [data-model.md](../data-model.md).
4. Raced against `deleteJob`, the row is gone afterwards (1,000 rounds).
5. Raced against each other, both changes are stored (1,000 rounds).
6. (Built) `upsertJob` with `NewJob.keepParams` leaves the params of an existing row, for `UPDATE` and `UPDATE_SPEC`,
   and writes them on a new or repaired row.

## Changed rules of existing operations

- `reclaimExpired`, `deregisterRunner`, `registerRunner`: a released job with a pause request becomes `PAUSED`.
- `claimDue`, `setPaused`: clear the request flag.

## Engine

`reschedule` computes the first fire and calls `updateSchedule`; `updateParams` validates the params and calls
`updateParams`. Both return the job as it is afterwards, or null when there is none. The start-up sync sets
`keepParams` when the declaration has no params (built).
