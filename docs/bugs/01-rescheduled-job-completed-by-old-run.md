# A re-created job is marked done by the old run

- **Severity:** High
- **Status:** Fixed (2026-12-29). `complete` also requires the row's `createdAt` to be the claim's, in both stores;
  `RecreatedJobContract` covers it. Still open: the heartbeat compares only owner and version, so it does not cancel the
  old run while the re-created job is claimed by the same runner at the same version; its result is refused.

## What happens

After `cancel` and `schedule` of the same key, the old run finishes and marks the **new** job `DONE` while the new run is still going.

## How to reproduce

1. Start a long-running job `k`.
2. `cancel("k")`, keeping the old run going (a job that ignores the interrupt).
3. `schedule` `k` again and let the new run start.
4. Let the old run finish.
5. `get("k")` reads `DONE`.

A test for this is in `RecreatedJobContract` (store contract, runs against every store). It is `@Disabled`; remove that line to run it. Not yet run.

## Where

A new row restarts its version at 1, so the old claim's fence still matches. `complete` checks cluster, key, owner and version only (`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/CompletionUpdate.kt` and the job store that applies it).

## Stack trace

None. Nothing throws; the result is just wrong.

## Suggested fix

Give each job row an identity that survives re-creation and include it in the fence. Changes engine and store SPI behaviour.
