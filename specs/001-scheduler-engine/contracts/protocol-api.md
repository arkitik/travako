# Contract: Public API (`travako-protocol`)

Package `io.arkitik.travako`. No dependencies. Authoritative signatures: `docs/design/v4-design.md` section 5; this file
lists what is public, what each element promises, and what the tests assert. No annotation is public or required.

| Type            | Kind            | Promise                                                                                              | Spec reference |
|-----------------|-----------------|------------------------------------------------------------------------------------------------------|----------------|
| `Job`           | fun interface   | `run(ctx)`: returning means success, throwing means failure                                          | FR-001         |
| `JobContext`    | interface       | `jobKey`, `handler`, `params`, `scheduledAt`, `attempt`, `runnerId`, `fence`, `idempotencyKey`, `isCancelled` | FR-010 |
| `Schedule`      | sealed          | `Cron`, `FixedRate`, `FixedDelay`, `Once` plus `@JvmStatic` factories `cron`, `every`, `afterEach`, `once` | FR-002   |
| `JobSpec`       | data class      | Validated definition; `builder()`, `forClass()`, `Misfire.FireNow/Skip`                              | FR-001, FR-003, FR-017 |
| `jobSpec(...)`  | Kotlin DSL      | `jobSpec(key, handler) {}` and `jobSpec<T : Job>(key) {}` (class handler)                            | FR-012         |
| `Travako`       | interface       | `schedule`, `scheduleIfAbsent`, `reschedule`, `updateParams`, `pause`, `resume`, `triggerNow`, `cancel`, `get`, `list`, `registerHandler` (two forms), `unregisterHandler`, `handlers`, `start`, `close` | FR-012, FR-013 |
| `JobView`       | data class      | Read model of a job                                                                                  | FR-012         |
| `JobStatus`     | enum            | `WAITING`, `RUNNING`, `PAUSED`, `DONE`, `FAILED`                                                     | data-model     |
| `JobFilter`     | data class      | `status`, `handler`, `limit`, `dueBefore`, `excludeHandlers`                                                                      | FR-012         |
| `TravakoListener` | interface     | Default no-op methods: `onClaimed`, `onStarted`, `onSucceeded`, `onFailed`, `onSkipped`, `onLeaseLost`, `onHandlerMissing`, `onStoreError` | FR-020 |
| `InvalidJobSpec`, `StoreFailure` | exceptions | Subtypes of `TravakoException`                                                         | FR-003         |

## Behavioural promises tested in this module

- `JobSpec` rejects every invalid case in the data-model table with a message that names the field (FR-003).
- `Schedule.cron` with a malformed expression is rejected when the job is created, not at first fire (FR-003).
- `schedule(spec)` is an upsert by key and does not change a running job's state; `scheduleIfAbsent` returns `true` only
  when it created the job (User Story 4, scenario 2).
- `pause`, `resume`, `triggerNow`, `cancel` return `false` when the job does not exist or is in the wrong state.
- `TravakoListener` methods never propagate exceptions into scheduling (enforced in the engine, FR-020).
- Java callers can use every element without Kotlin-specific syntax (JavaSmokeTest in `travako-engine`).

## Not part of this contract

No Spring `Trigger`, no `@TravakoJob`, no result type for `Job`, no classes from `travako-core-store`.
