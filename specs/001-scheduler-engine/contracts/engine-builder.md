# Contract: Engine builder and configuration (`travako-engine`)

Package `io.arkitik.travako.engine`. Signatures: `docs/design/v4-design.md` sections 5.5, 5.8 and 10.

## Builder (`TravakoEngine.builder()`)

| Method                       | Required | Meaning                                                                       |
|------------------------------|----------|-------------------------------------------------------------------------------|
| `cluster(name)`              | yes      | Cluster name (v3 "server key"); non-blank                                     |
| `store(TravakoStore)`        | yes      | Any store that passes the contract suite                                      |
| `runnerId(id)`               | no       | Default: host name plus a short random suffix                                 |
| `handler(name, Job)`         | no       | Register a named handler at build time; Kotlin lambda and Java lambda forms   |
| `job(JobSpec)`               | no       | Declared job, synced at `start()` (mode below)                                |
| `jobFactory(JobFactory)`     | no       | Resolves `class:<FQCN>` handlers; `ClassHandlers.allow("pkg")` for standalone |
| `clock(Clock)`               | no       | Clock for node-local timing (the negative handler cache); store decisions always use `StoreClock`. Default `Clock.systemUTC()` |
| `listener(TravakoListener)`  | no       | Event listener, repeatable                                                    |
| `workers(n)`                 | no       | Worker threads; default 10                                                    |
| `config { ... }`             | no       | Timings below                                                                 |
| `build()`                    | -        | Validates, returns a `Travako` that is not yet started                        |

`build()` throws `IllegalArgumentException` naming the missing or invalid element (FR-003). `start()` registers the runner,
syncs declared jobs, and starts the three loops; `close()` runs the graceful shutdown of design 7.5 (FR-011).

## Configuration (`EngineConfig`, defaults from design section 10)

| Setting                         | Default | Validation                                                   | Spec           |
|---------------------------------|---------|--------------------------------------------------------------|----------------|
| `poll.minInterval`              | 100 ms  | > 0                                                          | FR-021         |
| `poll.maxInterval`              | 5 s     | >= `minInterval`                                             | SC-004, SC-005 |
| `poll.batchSize`                | `workers` | >= 1                                                       | FR-006         |
| `heartbeat.interval`            | 10 s    | > 0                                                          | FR-008         |
| `lease`                         | 30 s    | >= 3 x `heartbeat.interval` (build fails otherwise)          | FR-008, SC-003 |
| `shutdownTimeout`               | 30 s    | >= 0                                                         | FR-011         |
| `misfireThreshold`              | 30 s    | >= 0                                                         | FR-017         |
| `housekeeping.interval`         | 1 h     | > 0                                                          | FR-021         |
| `housekeeping.retainDone`       | 2 d     | >= 0                                                         | -              |
| `housekeeping.retainRunners`    | 1 d     | >= 0                                                         | -              |
| `classHandlers.negativeCache`   | 1 min   | >= 0                                                         | FR-014         |
| `sync`                          | `DECLARED_WINS` | `DECLARED_WINS`, `CREATE_ONLY`, `OFF`                | FR-012         |

## Runtime behaviour promised

- Exactly three periodic activities per node (poller, heartbeat with reclaim, housekeeper), plus the worker pool (FR-021).
- A poll with no free worker makes no store call; `claimDue.limit` never exceeds free workers (FR-006).
- A local `schedule`, `triggerNow` or `resume` wakes the poller at once (User Story 4, SC-004).
- A claimed handler that cannot be resolved is released, excluded locally for `negativeCache`, and reported through
  `onHandlerMissing` (FR-014).
- `unregisterHandler` never interrupts a running job (FR-013).
- A lost lease sets `isCancelled`, fires `onLeaseLost`, and the result is dropped when `complete` returns `false` (FR-009).
- A listener exception is caught and logged and never reaches scheduling (FR-020).
