# Travako v4: Design Specification

|                    |                                                                                                  |
|--------------------|--------------------------------------------------------------------------------------------------|
| **Status**         | Proposal, for review                                                                             |
| **Target release** | 4.0.0 (a full break from 3.x)                                                                    |
| **Baseline**       | v3.0.3 plus the JPA removal (`f2b92b2`)                                                          |
| **Supersedes**     | The earlier sketch `.archify/travako-v4-20261213-222753` (same direction, now specified in full) |

## 1. Summary

Travako is a clustered job scheduler library: several application instances share one database, and every job runs on
exactly one instance at a time.

v3 reaches that goal with a leader, job assignment, event tables and about seven polling loops per node, spread over 64
modules. v4 reaches it with **one row per job, a lease on that row, and a conditional UPDATE**. Nodes compete for due
jobs; the database decides the winner. There is no leader, no assignment step and no event propagation.

|                                        | v3.0.3                                       | v4 target                                             |
|----------------------------------------|----------------------------------------------|-------------------------------------------------------|
| Maven modules                          | 65 POMs (48 jars)                            | 8 jars (+2 aggregator POMs)                           |
| Kotlin LOC (main)                      | ~9,300                                       | ~3,000 (target, not measured)                         |
| Layers between API and SQL             | 8 per aggregate, about 7 hops per call       | 2 (engine → `TravakoStore`)                           |
| Periodic loops per node                | 7 (8 with misfiring)                         | 3 (poller, heartbeat, housekeeper)                    |
| Idle DB statements per node per minute | about 35–40 (estimate from loop intervals)   | about 24                                              |
| Per-fire DB work                       | one UPDATE on every node, N−1 of them wasted | one claim and one completion, on the winner only      |
| Tables                                 | 6                                            | 2                                                     |
| Change propagation latency             | up to 30s (event polling)                    | up to the poll interval (5s default)                  |
| Public API depends on                  | Spring `Trigger`, radix operations           | nothing (plain Kotlin and Java)                       |
| Persistence                            | Exposed, hard-wired through radix            | `TravakoStore` SPI, Exposed implementation by default |
| Third-party runtime deps in the core   | Spring, radix (7 artifacts), Exposed         | kotlin-stdlib, slf4j-api                              |
| Tests                                  | none                                         | contract suite (TCK) plus unit and multi-node tests   |
| Largest class                          | unbounded (for example the 344-line `TravakoExposedDataSourceProperties`) | at most 150 lines, enforced by the build |

## 2. Why redesign: problems in v3

Everything below was observed in the v3.0.3 code.

**Structure**

- 8 layers per aggregate (domain, sdk-domain, sdk, operation, store, port, entity, adapter) times 4 aggregates (job,
  job-event, leader, runner) gives 32 leaf modules plus 16 aggregator POMs.
- "Mark assigned job as running" passes through about 7 hops and 9 types in 7 modules and ends in one conditional UPDATE
  (`RunnerJobExecutor` → `TravakoTransactionalExecutor` → `JobInstanceSdk` → `JobInstanceSdkImpl` →
  `MarkJobAsRunningOperationProvider` → `JobInstanceStore` → `JobInstanceStoreImpl`).
- 13 DTOs in `sdk-job` alone, mapped by hand at every hop. Four interfaces per entity (Store, Query, Creator, Updater).
  The `port` modules are pure DI wiring.
- Everything sits on the private radix framework (7 artifacts), which also fixes the Exposed and Spring versions users
  get.
- Two near-identical Exposed starters, and a 344-line copy of Spring's `DataSourceProperties`.
- A naming-strategy plugin and protocol module (about 10 lines of logic) whose prefix must be repeated by hand as the
  Liquibase parameter `travako.table-prefix`.

**Runtime**

- Every node schedules every job in its own `TaskScheduler`. On each fire all N nodes run an UPDATE and N−1 get "false".
- Leader election is read-then-write with no lock, version or compare-and-set. Leadership rotates every minute even when
  healthy, and the next leader is the runner with the **oldest** heartbeat, which is the one most likely to be dying.
- Jobs are reassigned to random runners every 30s, ignoring load and current ownership.
- Cross-node changes travel through event tables (`job_event`, `runner_job_event_state`), polled every 30s, with one
  query per event. The `RECOVER` event is never produced.
- Nodes compare `LocalDateTime.now()` against timestamps written by other nodes, so clock skew changes who is "alive".
- Nothing prevents overlapping runs: `RUNNING → RUNNING` is allowed.
- Coordination loops and user jobs share one pool of 10 scheduler threads. A slow job can starve heartbeats.
- `ShutdownTrigger` marks the runner DOWN but neither cancels futures nor releases its jobs.
- "Leader" loops (availability, recovery, misfiring, cleanup) run on every node at once.

**API and configuration**

- `org.springframework.scheduling.Trigger` is in the public API, yet only `CronTrigger` and `PeriodicTrigger` work.
  Anything else throws at runtime, and `fixedRate`, `initialDelay` and the cron zone are lost on persist.
- Jobs bind to the database by fully qualified class name (`Class.forName`), so a class rename breaks persisted jobs.
- Two job models: `JobInstanceBean` (no params, `singleRun` partly ignored) and `StatefulTravakoJob` through the
  registry.
- `TravakoJobExecutionResult.Success/Failure` are nested in a companion object. The builder uses `lateinit`, so a
  missing field fails only at runtime.
- The misfiring `enabled` default is `true` in the properties class but `matchIfMissing=false` on the bean. The README
  shows config keys that do not exist. `thread-pool.*` is silently ignored when the app already has a `TaskScheduler`.
  Everything uses the JVM default time zone.
- The only way to verify behaviour is the manual `travako-deploy` app. There are no tests in any module.

**Schema**

- No baseline DDL (only a migration), no indexes for the hot queries (`job_status`, `next_execution_time`,`runner_uuid`,
  `processed_flag`, `last_heartbeat_time`), and 255-character varchar UUIDs for every key.

## 3. Goals and non-goals

**Goals**

1. Light: few modules, few dependencies, few queries, small memory footprint.
2. Smooth: no leader hand-offs, no rebalancing, no 30-second propagation delays, graceful shutdown.
3. Correct under failure: at-least-once delivery, no overlapping runs of one job, recovery without human action.
4. Pluggable persistence: `TravakoStore` SPI with an Exposed implementation shipped by default, and a contract suite so
   any custom store can be verified.
5. Spring-free core with a thin Spring Boot starter.
6. A small, typed, Java-friendly API.
7. Testable without a database (in-memory store, fake clock).
8. Simple code: small single-purpose classes and a fixed structure, enforced by the build (sections 4.4 to 4.6).

**Non-goals**

- Exactly-once execution. v4 guarantees at-least-once plus fencing of store state; job side effects must be idempotent
  (see 7.4).
- Workflows, DAGs, job chaining, fan-out.
- Sub-second scheduling precision (the poll granularity is a configurable interval, 5s by default, with wake-ups at the
  exact due time).
- A web UI or REST management API (the facade makes one easy to build later).
- Source compatibility with v3 (see 15).

## 4. Architecture overview

### 4.1 Modules

| Module                                   | Purpose                                                                                                                       | Depends on                                                          |
|------------------------------------------|-------------------------------------------------------------------------------------------------------------------------------|---------------------------------------------------------------------|
| `travako-protocol`                       | Public contract: `Job`, `JobContext`, `Schedule`, `JobSpec`, the `Travako` facade, `JobView`, `JobFilter`, `TravakoListener` | none                                                                |
| `travako-core` (aggregator POM)          | Groups the four store modules below                                                                                           | n/a                                                                 |
| `travako-core/travako-core-store`        | The Store SPI: `TravakoStore` and its records                                                                                 | `travako-protocol`                                                  |
| `travako-core/travako-core-store-exposed`      | Default store implementation on Exposed (2 tables, DB-time `now()`)                                                           | `travako-core-store`, Exposed core/jdbc                             |
| `travako-core/travako-core-store-memory` | The in-memory reference store `InMemoryStore` (for tests, demos and prototypes; no persistence)                               | `travako-core-store`                                                |
| `travako-core/travako-core-tck`          | Contract test suite (one class per store role), fixtures, fake `Clock`                                                        | `travako-core-store`, JUnit 5                                       |
| `travako-engine`                         | The engine: poller, worker pool, heartbeat, housekeeper, schedule math, cron parser, `TravakoEngine.builder()`                | `travako-protocol`, `travako-core-store`, kotlin-stdlib, slf4j-api  |
| `travako-starter` (aggregator POM)       | Groups the starters                                                                                                           | n/a                                                                 |
| `travako-starter/travako-starter-spring` | Spring Boot auto-configuration, properties, bean discovery, optional Micrometer                                               | `travako-engine`, `travako-core-store-exposed`, spring-boot-autoconfigure, spring-boot-jdbc |
| `samples/travako-sample-spring`          | Runnable sample application (not a root module: never built by CI, never published)                                           | `travako-starter-spring`                                            |
| `travako-liquibase`                      | v4 baseline changelog and the v3 to v4 migration (unchanged name)                                                             | none at runtime (`liquibase-core` is `provided`: the user brings it) |

That is 8 jar modules plus 2 aggregator POMs.

```mermaid
flowchart BT
    protocol["travako-protocol"]
    store["travako-core-store"]
    exposed["travako-core-store-exposed"]
    memory["travako-core-store-memory"]
    tck["travako-core-tck"]
    engine["travako-engine"]
    starter["travako-starter-spring"]
    store --> protocol
    exposed --> store
    memory --> store
    tck --> store
    tck -.->|test scope| memory
    engine --> protocol
    engine --> store
    starter --> engine
    starter --> exposed
```

`travako-core-tck` is a test-scoped artifact: custom store authors use it to verify their store. `InMemoryStore` is its
own module, `travako-core-store-memory`: `travako-engine` and the starter use it in their tests, and the TCK uses it for its
own self-tests only (test scope).

v3 already has aggregator POMs named `travako-core`, `travako-engine`, `travako-protocol` and `travako-starter`. v4
reuses those directories and artifact ids with new content, so the v3 child modules (`travako-core-*`,
`travako-engine-*`, `travako-protocol-*`, `travako-plugin`, `travako-starter-*`) are removed first (see the roadmap).
Also gone: radix, `TravakoTransactionalExecutor`, the naming-strategy plugin and `travako-deploy` as a module (it becomes
the samples under `samples/`).

### 4.2 Components

```mermaid
flowchart LR
    subgraph App["Application instance (runner)"]
        API["Travako facade"]
        ENG["Engine (travako-engine)"]
        POLL["Poller"]
        HB["Heartbeat"]
        HK["Housekeeper"]
        WK["Worker pool"]
        H["Job handlers"]
        API --> ENG
        ENG --> POLL
        ENG --> HB
        ENG --> HK
        POLL --> WK
        WK --> H
    end
    ENG -->|" TravakoStore SPI "| ST["Store implementation"]
    ST --> DB[("Database: travako_job, travako_runner")]
    OTHER["Other runners"] --> DB
```

### 4.3 Principles

1. **The row is the truth.** All coordination state lives in `travako_job`. There is nothing to replicate and nothing to
   hold in memory between polls except running tasks.
2. **Every state change is one conditional UPDATE.** Correctness comes from `WHERE` clauses and a version counter, not
   from locks, `SELECT ... FOR UPDATE` or transactions that span a job.
3. **No node is special.** Any node can claim, recover or purge. Losing any node loses only its running jobs, which are
   reclaimed after their lease expires.
4. **Local state is a cache of one thing:** the set of tasks currently executing.
5. **The engine never sees SQL; the store never sees schedules.** The store persists and claims; the engine computes the
   next fire time.

### 4.4 Code structure rules

The code base follows a fixed, small structure. The rules are enforced by the build (section 4.6), not left to review.

| #  | Rule                                                                                                                                                                                                                                                                         | Why                                                          |
|----|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|--------------------------------------------------------------|
| 1  | **One responsibility per class.** It can be described in one sentence without "and".                                                                                                                                                                                         | Small classes that are easy to name, test and replace        |
| 2  | **Hard limits:** class at most 150 lines, function at most 20 lines, at most 4 constructor or function parameters, cyclomatic complexity at most 8, nesting depth at most 3, at most 10 functions per class, at most 3 returns per function. Tests are exempt from size limits. | Keeps every unit readable in one screen                      |
| 3  | **Interfaces only at real boundaries:** the public API, the Store SPI roles, `JobFactory`, `Loop`, `Clock`. No interface per class, no `Impl` suffix. Implementations are named for what they are (`ExposedJobStore`, `InMemoryJobStore`).                                   | No ceremony; v3 had four interfaces per entity               |
| 4  | **Two layers only:** engine → store roles. No DTOs that mirror records, no mappers between identical shapes, no "service" layer. Data is immutable (`data class`, `sealed interface`).                                                                                       | v3 had 8 layers and about 7 hops per call                    |
| 5  | **Dependencies point one way:** `travako-protocol` ← `travako-core-store` ← `travako-engine`. `travako-core-store-exposed`, `travako-core-store-memory` and `travako-core-tck` depend only on `travako-core-store` (the TCK also on the memory store, test scope, for its own tests). `travako-starter-spring` only wires. The engine never imports Spring, Exposed or JDBC.       | Keeps the core framework-free and the store replaceable      |
| 6  | **Framework code lives in the starter only.** No annotations anywhere else, and no annotation processing at all.                                                                                                                                                             | Spring-free engine, no processor complexity                  |
| 7  | **Constructor injection, no hidden state:** no singletons, no static mutable state, no service locators. Time comes from `store.now()` or an injected `Clock`; threads from injected executors.                                                                              | Deterministic tests with a fake clock                        |
| 8  | **`internal` by default.** Public: `travako-protocol`, the SPI in `travako-core-store`, `TravakoEngine` and its builder, and the starter's properties. `explicitApi()` is on in protocol, core-store and engine.                                                              | A small public surface is a small compatibility promise      |
| 9  | **Packages:** one root package per module (4.5), at most one level of sub-packages, named by feature. No package is split across modules. No `util`, `common`, `helper` or `support` packages, and no class names ending in `Impl`, `Manager`, `Util`, `Utils`, `Helper` or `Processor`. | Names say what a class does, and nothing becomes a dump      |
| 10 | **Errors:** a small typed hierarchy in the protocol (`TravakoException`, `InvalidJobSpec`, `StoreFailure`). `catch (Throwable)` is allowed only at two boundaries: the worker that runs job code, and listener calls.                                                         | Failures are visible, and user code cannot break the engine  |
| 11 | **Tests mirror classes:** one test class per production class, same package. Sources live in `src/main/kotlin` and `src/test/kotlin` (v3 kept Kotlin under `src/main/java`).                                                                                                  | Easy to find, easy to keep complete                          |
| 12 | **Logging:** one `private val log = LoggerFactory.getLogger(...)` per class; no logging helper.                                                                                                                                                                              | No hidden abstractions                                       |

### 4.5 Package and class layout

About 55 classes in total. Each row states the class's single responsibility; none is expected to exceed the 150-line
limit.

**`travako-protocol`** (root package `io.arkitik.travako`)

| Class                                                | Responsibility                                                              |
|------------------------------------------------------|-----------------------------------------------------------------------------|
| `Job`, `JobContext`                                  | The contract a job implements, and what it sees while running               |
| `Schedule`                                           | The four schedule kinds (sealed), with Java factories                       |
| `JobSpec`, `JobSpec.Builder`                         | An immutable job description; the builder only validates                    |
| `JobSpecDsl.kt`                                      | The `jobSpec { }` Kotlin functions                                          |
| `Travako`                                            | The facade interface (jobs, handlers, lifecycle)                            |
| `JobView`, `JobStatus`, `JobFilter`                  | Read model of a job, its states, and list criteria                          |
| `TravakoListener`                                    | Observation hooks                                                           |
| `TravakoException`, `InvalidJobSpec`, `StoreFailure` | The typed errors                                                            |

**`travako-core/travako-core-store`** (`io.arkitik.travako.store`): the SPI, split into role interfaces so that every
consumer depends only on the role it uses.

| Class                                                                                                                             | Responsibility                                       |
|-----------------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------|
| `StoreClock`                                                                                                                      | The authoritative time (`now()`)                     |
| `RunnerStore`                                                                                                                     | Register, heartbeat and deregister a runner          |
| `JobStore`                                                                                                                        | Create, read, update and delete job rows             |
| `ClaimStore`                                                                                                                      | Claim due jobs and complete a claim                  |
| `MaintenanceStore`                                                                                                                | Reclaim expired leases, purge old rows               |
| `TravakoStore`                                                                                                                    | Composite of the five roles; adds no methods         |
| `JobRecord`, `NewJob`, `UpsertResult`, `ClaimRequest`, `ClaimResult`, `Claim`, `Outcome`, `NextFire`, `RunnerInfo`, `RunningRow`, `PurgeResult` | Immutable records, one file each                     |
| `CompletedJob`                                                                                                                    | The row after a `complete`; every store uses it      |

**`travako-core/travako-core-store-exposed`** (`io.arkitik.travako.store.exposed`)

| Class                                                               | Responsibility                                                         |
|---------------------------------------------------------------------|------------------------------------------------------------------------|
| `ExposedStore`                                                      | Assembles the four role classes and `DbClock` with Kotlin `by` delegation, and nothing else |
| `ExposedJobStore`, `ExposedClaimStore`, `ExposedRunnerStore`, `ExposedMaintenanceStore` | One role each, over the tables                          |
| `DbClock`, `DatabaseTime`                                           | Cache the database time with a monotonic offset; read it as an offset date-time |
| `StoreParts`                                                        | Builds the roles over one `DataSource` and applies the schema mode     |
| `Transactions`, `JobUpserts`, `JobChanges`, `JobPauses`, `JobReleases`, `DamagedRows` | One short transaction per call; the upsert, schedule or params change, pause and release statements; the quarantine of unreadable rows |
| `ClaimQuery`, `PortableWinner`                                      | Candidate query; the claim                                             |
| `SchemaCheck`                                                       | Schema modes none, validate, create                                    |
| `JobTable`, `RunnerTable`                                           | Table definitions (prefix applied)                                     |
| `JobRowMapper`                                                      | Row ↔ `JobRecord`                                                      |
| `ScheduleColumns`                                                   | `Schedule` ↔ its columns                                               |
| `ParamsJson`                                                        | Params map ↔ JSON text (lives here, not in the engine)                 |
| `ExposedStoreConfig`                                                | Table prefix, schema mode                                               |
| `SchemaCheck`                                                       | Validates (or creates) the tables at startup                           |

**`travako-core/travako-core-store-memory`** (`io.arkitik.travako.store.memory`)

| Class                                                                                    | Responsibility                                              |
|------------------------------------------------------------------------------------------|-------------------------------------------------------------|
| `InMemoryStore`                                                                          | Assembles the in-memory role classes                        |
| `InMemoryJobStore`, `InMemoryClaimStore`, `InMemoryRunnerStore`, `InMemoryMaintenanceStore` | One role each, over `InMemoryState`                     |
| `InMemoryState`                                                                          | The shared maps and their locking                           |
| `JobChange`                                                                              | What an upsert, a schedule change or a pause makes of a row |

**`travako-core/travako-core-tck`** (`io.arkitik.travako.store.tck`)

| Class                                                                                    | Responsibility                                              |
|------------------------------------------------------------------------------------------|-------------------------------------------------------------|
| `JobStoreContract`, `ClaimStoreContract`, `RunnerStoreContract`, `MaintenanceStoreContract`, `ClaimRaceContract` | One abstract contract test class per role, plus the race test |
| `ClaimFilterContract`, `CompleteContract`, `JobStateContract`, `JobSpecUpdateContract`, `PauseReleaseContract` | Further per-role contracts (claim filters, `complete`, job state rules) that `TravakoStoreContract` also runs |
| `StoreContract`, `ContractFixtures`                                                       | The base class every contract extends and shared test data |
| `TravakoStoreContract`                                                                   | Composes the role contracts for a complete store; `callerStores` is its hook for stores with several instances over one backing |
| `MutableClock`                                                                           | A clock tests can advance                                   |

**`travako-engine`** (`io.arkitik.travako.engine`, with sub-packages `loop`, `run`, `event`, `handler`, `schedule`)

| Class                                                                | Responsibility                                                            |
|----------------------------------------------------------------------|---------------------------------------------------------------------------|
| `TravakoEngine`                                                      | Only the `builder()` entry point                                          |
| `EngineBuilder`, `EngineConfig`                                      | Collect and validate settings; the immutable settings                     |
| `EngineSettings`, `EngineWiring`                                     | What the builder collected, and the assembly of every engine part (the only place that knows them all) |
| `TravakoRuntime`                                                     | Start the loops, and stop gracefully (section 7.5)                        |
| `DeclaredJobSync`                                                    | Applies the code-declared jobs at `start()` according to `sync` (`declared-wins`, `create-only`, `off`) |
| `TravakoFacade`                                                      | Implements `Travako` by delegating to `JobAdmin`, `HandlerRegistry`, `TravakoRuntime` |
| `HostName`                                                           | The name of this machine, for the runner row and the default runner id   |
| `JobAdmin`                                                           | Job management over `JobStore` (schedule, reschedule, pause, cancel, ...) |
| `loop.Loop`, `loop.LoopScheduler`                                    | A unit of periodic work (`tick(): Duration`), and what runs it again and again |
| `loop.TaskScheduler`                                                 | Runs a task after a delay (`ExecutorTaskScheduler` in production; a manual one in tests moves virtual time) |
| `loop.RunningWork`                                                   | A run in progress that a loop may cancel; `run.RunContext` implements it, so `loop` does not depend on `run` |
| `loop.PollLoop`, `loop.HeartbeatLoop`, `loop.LeaseSweep`, `loop.LeaseWatch`, `loop.HousekeepingLoop` | The five loops of section 7.1, one each |
| `loop.PollWakeup`                                                    | The signal the facade uses to wake the poller                             |
| `run.WorkerPool`                                                     | A bounded executor that reports its free slots                            |
| `run.JobRunner`                                                      | Runs one claim from handler to completion                                 |
| `run.Completions`                                                    | Keeps an outcome whose store write failed and retries it in the lease sweep that follows each successful heartbeat; never drops or rewrites it because of an outage; only a Failed outcome refused 3 times while the store answers gets a shortened error text in plain ASCII |
| `run.RunExecutor`                                                    | Calls the handler, catches what it throws, reports to the listeners       |
| `run.TimeoutWatch`                                                   | Enforces `JobSpec.timeout`: interrupts the worker, sets `isCancelled`, the run counts as a failure |
| `run.MisfireCheck`                                                   | Decides whether a claim is a misfire and what to do                       |
| `run.OutcomeFactory`, `run.Backoff`                                  | Turn a run result into an `Outcome`; compute retry delays                 |
| `run.RunClock`                                                       | The store time of one run, carried on by the monotonic clock in an outage |
| `run.RunningJobs`                                                    | Tracks running jobs and cancels them on shutdown (lease loss: `LeaseSweep`, `LeaseWatch`) |
| `run.RunContext`                                                     | Implements `JobContext`                                                   |
| `event.ListenerDispatcher`                                           | Sends every event to all listeners; a listener that throws is logged and skipped |
| `handler.HandlerRegistry`                                            | Thread-safe name → `Job` map                                              |
| `handler.JobResolver`                                                | Registry first, then the `JobFactory`                                     |
| `handler.JobFactory`, `handler.ClassHandlers`                        | The factory interface, and its default allow-list implementation          |
| `handler.MissingHandlerCache`                                        | Negative cache with a TTL                                                 |
| `schedule.NextFireCalculator`                                        | Entry point: picks the calculator for a `Schedule`                        |
| `schedule.CronNextFire`, `FixedRateNextFire`, `FixedDelayNextFire`, `OnceNextFire` | One next-fire rule each                                     |
| `schedule.CronParser`, `CronField`, `CronExpression`                 | Parse and match six-field cron                                            |
| `schedule.FirstFire`                                                 | First fire time when a job is scheduled                                   |
| `schedule.LongestWait`                                               | Caps any delay, period, backoff or timeout at 100 years                  |

**`travako-starter/travako-starter-spring`** (`io.arkitik.travako.spring`)

| Class                                          | Responsibility                                                    |
|------------------------------------------------|-------------------------------------------------------------------|
| `TravakoAutoConfiguration`                     | Wires the engine, and nothing else                                |
| `TravakoStoreAutoConfiguration`                | The default Exposed store; backs off for a custom `TravakoStore` bean |
| `TravakoProperties` (and nested classes)       | Binds `arkitik.travako.*`                                         |
| `JobBeans`                                     | Finds `Job` beans and names them as handlers                      |
| `SpecBeans`                                    | Collects the declared `JobSpec` beans                             |
| `BeanJobFactory`                               | Resolves class handlers to beans                                  |
| `TravakoLifecycle`                             | `SmartLifecycle`: starts and stops the engine                     |
| `TravakoMetrics`, `TravakoMetricsAutoConfiguration`     | The metrics listener, and its conditional wiring         |

Engine collaboration. Each loop depends only on the store role it needs:

```mermaid
flowchart LR
    Facade["TravakoFacade"] --> Admin["JobAdmin"]
    Facade --> Handlers["HandlerRegistry"]
    Facade --> Runtime["TravakoRuntime"]
    Facade --> Wake["PollWakeup"]
    Runtime --> Sched["LoopScheduler"]
    Sched --> Poll["PollLoop"]
    Sched --> Beat["HeartbeatLoop"]
    Sched --> Sweep["LeaseSweep"]
    Beat -.wakes.-> Sweep
    Sched --> Keep["HousekeepingLoop"]
    Wake --> Poll
    Poll --> Pool["WorkerPool"]
    Pool --> Runner["JobRunner"]
    Runner --> Resolver["JobResolver"]
    Resolver --> Handlers
    Admin --> JS["JobStore"]
    Poll --> CS["ClaimStore"]
    Runner --> CS
    Beat --> RS["RunnerStore"]
    Beat --> MS["MaintenanceStore"]
    Keep --> MS
```

### 4.6 Enforcement

The build fails when a rule is broken. No baseline file is allowed for new code, and a suppression needs an inline
comment that says why.

| Tool                                                                                | What it enforces                                                                                                                                                                                                                                                                                                                       |
|-------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| **detekt** (`config/detekt/detekt.yml`, `detekt-cli` run by `maven-antrun-plugin` in `verify`)  | The limits of rule 2 (`LargeClass`, `LongMethod`, `LongParameterList`, `CyclomaticComplexMethod`, `NestedBlockDepth`, `TooManyFunctions`, `ReturnCount`); forbidden class names (`ClassNaming`). Runs in full analysis mode with the module class path (`LongParameterList` needs type resolution). It does not hold per-module import rules: detekt cannot give each module its own `ForbiddenImport` list |
| **Maven Enforcer** (`bannedDependencies`, in each of the core, engine and protocol module POMs)          | Module direction (rule 5): Spring, Exposed and radix are banned from protocol, core-store, core-store-memory, core-tck and engine, transitively; the ban on an engine dependency on a store implementation is added with spec 002, when one exists (R3) |
| **ArchUnit** (a small `PackageRulesTest` in each module that has sub-packages)      | No framework imports (`org.springframework`, `org.jetbrains.exposed`, `io.arkitik.radix`); no package cycles; `engine.loop` does not use `engine.run` internals; nothing but the starter depends on the root `engine` package (this last rule belongs to the starter module, spec 003, and is not in the engine's test) |
| **Kotlin `explicitApi()`** (`-Xexplicit-api=strict`, main sources only)             | Visibility (rule 8) in protocol, core-store and engine                                                                                                                                                                                                                                                                                 |

All of this runs in `mvn verify`. The detekt route (CLI through the Ant task, no Maven plugin) was settled in phase 1 of
the roadmap; see `specs/001-scheduler-engine/research.md` R1 to R4. `java.sql` imports and undocumented public API are
not checked by detekt: the Enforcer ban keeps JDBC drivers out of the core modules, and public API documentation is
reviewed.

## 5. Public API

All types live in `io.arkitik.travako` (module `travako-protocol`). Examples are Kotlin, with Java equivalents where they
differ.

### 5.1 Jobs

```kotlin
fun interface Job {
    /** Throw to signal failure. Returning normally means success. */
    fun run(ctx: JobContext)
}

interface JobContext {
    val jobKey: String
    val handler: String
    val params: Map<String, String>
    val scheduledAt: Instant      // the fire time this run is for (not "now")
    val attempt: Int              // 1 for the first try
    val runnerId: String
    val fence: Long               // grows with every claim of this job; pass it to downstream writes
    val idempotencyKey: String    // "<cluster>/<jobKey>/<scheduledAt>", stable across retries and reclaims
    val isCancelled: Boolean      // true after shutdown, timeout or a lost lease; see 7.4
}
```

There is no result type: a job succeeds by returning and fails by throwing. This removes the nested `Success`/`Failure`
companion types and the `runCatching` wrapper of v3.

### 5.2 Schedules

```kotlin
sealed interface Schedule {
    data class Cron(val expression: String, val zone: ZoneId = ZoneOffset.UTC) : Schedule
    data class FixedRate(val period: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule
    data class FixedDelay(val delay: Duration, val initialDelay: Duration = Duration.ZERO) : Schedule
    data class Once(val at: Instant) : Schedule

    companion object {                       // @JvmStatic factories for Java
        @JvmStatic
        fun cron(expr: String, zone: ZoneId = ZoneOffset.UTC): Schedule = Cron(expr, zone)
        @JvmStatic
        fun every(period: Duration): Schedule = FixedRate(period)
        @JvmStatic
        fun afterEach(delay: Duration): Schedule = FixedDelay(delay)
        @JvmStatic
        fun once(at: Instant): Schedule = Once(at)
    }
}
```

- `Cron` uses the six-field Spring format (`second minute hour day month weekday`). The zone defaults to UTC instead of
  the JVM default, and **is persisted**.
- `FixedRate`: the next fire is `scheduledAt + period`, never earlier than now.
- `FixedDelay`: the next fire is `completionTime + delay`.
- `Once`: fires at `at`, then ends as `DONE` (or `FAILED` after the retries are used up).

### 5.3 Job specification

```kotlin
data class JobSpec(
    val key: String,                              // unique within the cluster
    val handler: String,                          // name a node registered with the engine
    val schedule: Schedule,
    val params: Map<String, String> = emptyMap(),
    val misfire: Misfire = Misfire.FireNow,
    val maxAttempts: Int = 1,                     // tries per fire (1 = no retry)
    val backoff: Duration = Duration.ofSeconds(30), // delay before retry n is backoff * n
    val timeout: Duration? = null,                // interrupts the worker and counts as a failure
    // backoff, timeout and Schedule's initialDelay are stored in ms: finer values raise InvalidJobSpec
) {
    sealed interface Misfire {
        data object FireNow : Misfire;
        data object Skip : Misfire
    }
    class Builder(key: String, handler: String) { /* fluent, immutable result */ }
    companion object {
        @JvmStatic
        fun builder(key: String, handler: String) = Builder(key, handler)

        /** Handler becomes "class:<FQCN of jobClass>", resolved on each node by its JobFactory (section 5.8). */
        @JvmStatic
        fun forClass(key: String, jobClass: Class<out Job>) = Builder(key, "class:" + jobClass.name)
    }
}

// Kotlin DSL
fun jobSpec(key: String, handler: String, block: JobSpec.Builder.() -> Unit): JobSpec
inline fun <reified T : Job> jobSpec(key: String, block: JobSpec.Builder.() -> Unit): JobSpec  // class handler
```

The builder checks required fields in the constructor (key, handler) and in `build()` (schedule), with a clear
`IllegalArgumentException`, not a `lateinit` failure.

### 5.4 The facade

```kotlin
interface Travako : AutoCloseable {
    // jobs
    fun schedule(spec: JobSpec): JobView           // upsert by key (does not touch RUNNING state)
    fun scheduleIfAbsent(spec: JobSpec): Boolean   // true if created, false if the key already existed (idempotent startup code)
    fun reschedule(key: String, schedule: Schedule): JobView?
    fun updateParams(key: String, params: Map<String, String>): JobView?
    fun pause(key: String): Boolean
    fun resume(key: String): Boolean
    fun triggerNow(key: String): Boolean           // true if the job was WAITING and is now due
    fun cancel(key: String): Boolean               // deletes the job
    fun get(key: String): JobView?
    fun list(filter: JobFilter = JobFilter()): List<JobView>

    // handlers (what this node can run), changeable while running
    fun registerHandler(name: String, job: Job)
    fun registerHandler(jobClass: Class<out Job>, job: Job)  // registers "class:<FQCN>"
    fun unregisterHandler(name: String): Boolean             // running jobs are not interrupted
    fun handlers(): Set<String>

    fun start()
    override fun close()   // graceful shutdown (section 7.5); redeclared so that Java sees no `throws Exception`
}

data class JobView(
    val key: String, val handler: String, val schedule: Schedule, val params: Map<String, String>,
    val status: JobStatus, val nextFireAt: Instant?, val lastFireAt: Instant?,
    val owner: String?, val attempt: Int,
    val lastError: String?, val leaseUntil: Instant?,
)
enum class JobStatus { WAITING, RUNNING, PAUSED, DONE, FAILED }

data class JobFilter(
    val status: Set<JobStatus> = emptySet(),  // empty = any status
    val handler: String? = null,              // null = any handler
    val limit: Int = 1000,                    // at least 1; applied after the criteria
    val dueBefore: Instant? = null,           // only jobs whose next fire is earlier
    val excludeHandlers: Set<String> = emptySet(),
)
```

The protocol module has no dependencies, so it contains only this interface. The implementation is built with
`TravakoEngine.builder()` in `travako-engine` (section 5.5).

`schedule`, `reschedule` and `updateParams` take effect for the next fire; a run already in progress is not interrupted.
A schedule changed during a run decides the next fire however the run ends: a pending retry of the old fire is dropped
(`attempt` starts at 0 again), and a `Once` job does not finish until it has run at its new time (rule 15). A new time
that passed while the old run held the job is due at once and is not a misfire. A changed `FixedRate` or `FixedDelay`
schedule first fires `initialDelay` after the change, so it can run again right after the current run, as an idle job
would.

`reschedule` and `updateParams` each write only what they name (rule 16 of section 6.2). A schedule and params changed
at the same time from two nodes are both kept, and a job cancelled meanwhile stays cancelled: the call returns null.
Changes made on one node are seen by the others within one poll interval, because nodes read the row, not a cache.

### 5.5 Standalone use (no Spring)

```kotlin
val travako: Travako = TravakoEngine.builder()           // io.arkitik.travako.engine, module travako-engine
    .cluster("billing")                                  // v3 "server-key"
    .runnerId("billing-1")
    .store(ExposedStore(dataSource))                     // travako-core-store-exposed; any TravakoStore works
    .handler("daily-report", Job { ctx -> report(ctx.params["day"]) })
    .handler("cleanup") { ctx -> cleanup() }
    .job(jobSpec("nightly", "daily-report") {            // declared at start (see sync modes, section 8)
        schedule(Schedule.cron("0 0 2 * * *"))
    })
    .workers(10)
    .build()

travako.start()                                          // registers the runner and starts the five loops
// ... jobs can be added, changed and removed at any time (section 5.8)
travako.close()                                          // graceful shutdown (section 7.5)
```

```java
Travako travako = TravakoEngine.builder()
        .cluster("billing").runnerId("billing-1")
        .store(new ExposedStore(dataSource))
        .handler("daily-report", ctx -> report(ctx.getParams().get("day")))
        .build();
travako.start();
travako.schedule(JobSpec.builder("nightly", "daily-report")
        .schedule(Schedule.cron("0 0 2 * * *"))
        .build());
```

### 5.6 Spring Boot use

There is **no annotation** and no annotation processing. The starter discovers plain beans:

- Every `Job` bean is registered as a handler under its bean name **and** under `class:<FQCN>`. Beans that
  share a class get their bean names only, with a WARN: schedule their jobs by bean name.
- Every `JobSpec` bean, and every element of a `List<JobSpec>` or `Set<JobSpec>` bean, is a declared job, synced at
  startup according to `sync` (section 8). One key is one job: the same spec twice is merged with a WARN, two different
  specs with one key fail the start; arrays, maps and untyped collections are not read (a WARN names the bean).

```kotlin
@Component("daily-report")
class DailyReport(private val reports: ReportService) : Job {
    override fun run(ctx: JobContext) = reports.generate(ctx.scheduledAt)
}

@Configuration
class TravakoJobs {
    @Bean
    fun nightlyReport(): JobSpec = jobSpec("nightly-report", "daily-report") {
        schedule(Schedule.cron("0 0 2 * * *", ZoneId.of("Asia/Amman")))
    }
}
```

```yaml
arkitik:
  travako:
    cluster: billing
    # everything else has a default (section 10)
```

Lifecycle: handlers are registered and the engine started in a `SmartLifecycle` bean (phase `DEFAULT_PHASE - 2048 - 100`)
after the context is built, so a `Job` bean may inject the `Travako` facade. In Spring Boot 4.0.5 the web server's
graceful shutdown is at `DEFAULT_PHASE - 1024` and its start/stop at `DEFAULT_PHASE - 2048`; phases start from low to high
and stop from high to low, so the engine starts before the web server accepts traffic, and on stop the web server drains
and stops first, then the engine closes and hands its running jobs back, and the connection pool closes last (bean
destruction follows the lifecycle stop). Keep `spring.lifecycle.timeout-per-shutdown-phase` larger than
`arkitik.travako.shutdown-timeout` (the starter warns when it is not). An application's own `Travako`, `TravakoStore`
or bean named `travakoLifecycle` replaces the starter's. Several nodes may start at once with `schema-mode: create` (creation is
serialized by a database lock, see 6.4); Liquibase with `validate` is still the way for production. A complete application is in
`samples/travako-sample-spring` (not in the root build; install the starter first, then `mvn -f` on its POM).

Dependency for a Spring Boot app: `travako-starter-spring` (which brings `travako-engine` and `travako-core-store-exposed`). To
use another store, exclude `travako-core-store-exposed` and expose a `TravakoStore` bean. Jobs that exist only in the database
(added at runtime) need no declaration at all.

### 5.7 Handler binding

A job row stores a **handler name**. A node can run a job only if it has that handler, either registered by name or
resolvable by the `JobFactory`. There are two kinds of handler name:

- **Named handlers**, such as `daily-report`: registered explicitly (`.handler(...)`, `registerHandler(...)`, or a `Job`
  bean in Spring). Renaming or moving the class never breaks persisted jobs.
- **Class handlers**, `class:<FQCN>`: created by `JobSpec.forClass(...)` or `jobSpec<MyJob>(...)`, and by the v3
  migration (section 15). A `Job` bean is already registered under its class handler, so the name works on any node
  that has the bean. On a node without it, the `JobFactory` decides (section 5.8).

This supports mixed-version clusters (section 7.6): a node only claims jobs it can run.

### 5.8 Registering jobs at runtime

v3 let callers add jobs while the application ran (`JobInstancesRegistry.registerJob`, `unregisterJob`,
`updateJobParams`, `updateJobTrigger`). v4 keeps this, through the `Travako` facade, in three forms.

**1. A new job on an existing handler.** This is the common case.

```kotlin
travako.schedule(jobSpec("welcome-$userId", "send-welcome") {
    schedule(Schedule.once(Instant.now().plusSeconds(3600)))
    params("userId" to userId)
    maxAttempts(3)
})
travako.scheduleIfAbsent(spec)       // does nothing if the key exists (replaces "if (!jobRegistered) registerJob")
```

- One `upsertJob` writes the row. There is no restart, no event table and no per-node cache to refresh.
- The calling node's poller is woken at once. Every other node with the handler sees the row within `poll.max-interval`
  (5s). Whichever node claims it first runs it (section 7.7).
- `cancel(key)`, `updateParams`, `reschedule`, `pause` and `resume` take effect the same way.

**2. A new handler at runtime.**

```kotlin
travako.registerHandler("report-v2", Job { ctx -> reportV2(ctx) })
travako.unregisterHandler("report-v1")
```

The engine reads its handler set at every poll, so a registration is effective on the next poll and needs no restart.
Unregistering stops new claims for that handler but never interrupts a running job.

**3. A class-based job, with the factory fallback.**

```kotlin
travako.schedule(jobSpec<OrderSyncJob>("sync-orders") { schedule(Schedule.every(Duration.ofMinutes(5))) })
```

The row's handler is `class:com.acme.OrderSyncJob`. Nodes resolve unknown class handlers through a `JobFactory`:

```kotlin
fun interface JobFactory { fun create(jobClassName: String): Job? }   // null = cannot run it on this node
```

- **Spring starter:** an existing bean of that type. Non-bean classes are instantiated by reflection only if their
  package is listed in `arkitik.travako.class-handlers.instantiate-packages` (empty by default).
- **Standalone:** `TravakoEngine.builder().jobFactory(ClassHandlers.allow("com.acme.jobs"))` (no-arg constructor).
- The factory accepts only classes assignable to `Job`: the row is data in a shared table, so it must never select an
  arbitrary class.
- When a node claims a class handler and cannot resolve it, it releases the claim, skips that handler for a minute
  (`class-handlers.negative-cache`), logs a warning and fires `onHandlerMissing`. Other nodes keep claiming it
  (section 7.6).

## 6. Store SPI

The SPI lives in `travako-core-store`. It is the only thing the engine uses to reach persistence.

### 6.1 Interface

```kotlin
interface StoreClock {
    fun now(): Instant                       // authoritative clock (the DB clock in the Exposed store)
}

interface RunnerStore {
    fun registerRunner(runner: RunnerInfo)   // upsert; releases what an earlier process with this id left RUNNING (rule 7, 7.5)
    fun heartbeat(cluster: String, runnerId: String, leaseUntil: Instant): Boolean  // false: the runner row is gone
    fun runningOf(cluster: String, runnerId: String): List<RunningRow>
    fun deregisterRunner(cluster: String, runnerId: String): Int  // marks DOWN, releases its RUNNING jobs
}

interface MaintenanceStore {                 // recovery and cleanup
    fun reclaimExpired(cluster: String): Int // RUNNING jobs whose lease expired go back to WAITING
    fun purge(cluster: String, doneBefore: Instant, runnersBefore: Instant, keepJobs: Set<String> = emptySet()): PurgeResult
}

interface JobStore {                         // job management, used by the facade
    fun upsertJob(job: NewJob): UpsertResult   // NewJob.onConflict = UPDATE | KEEP
    fun updateSchedule(cluster: String, key: String, schedule: Schedule, nextFireAt: Instant): Boolean
    fun updateParams(cluster: String, key: String, params: Map<String, String>): Boolean
    fun deleteJob(cluster: String, key: String): Boolean
    fun find(cluster: String, key: String): JobRecord?
    fun list(cluster: String, filter: JobFilter): List<JobRecord>
    fun setPaused(cluster: String, key: String, paused: Boolean): Boolean
    fun triggerNow(cluster: String, key: String): Boolean
}

interface ClaimStore {                       // execution, used by the poll loop and the workers
    fun claimDue(request: ClaimRequest): ClaimResult
    fun complete(claim: Claim, outcome: Outcome): Boolean
}

/** What a complete store implements and what the engine builder accepts. No methods of its own. */
interface TravakoStore : StoreClock, RunnerStore, MaintenanceStore, JobStore, ClaimStore

data class ClaimRequest(
    val cluster: String, val runnerId: String,
    val handlers: Set<String>,          // exact handler names this node can run
    val handlerPrefixes: Set<String>,   // e.g. "class:" (resolved lazily by the JobFactory); empty if no factory
    val excludeHandlers: Set<String>,   // handlers this node recently failed to resolve
    val limit: Int, val leaseDuration: Duration,
)
data class ClaimResult(val claims: List<Claim>, val nextWakeAt: Instant?)  // nextWakeAt: earliest future due time seen
data class Claim(val job: JobRecord, val scheduledAt: Instant, val fence: Long)
data class RunningRow(val key: String, val version: Long, val createdAt: Instant)
data class UpsertResult(val job: JobRecord, val created: Boolean)

sealed interface Outcome {
    data class Succeeded(val next: NextFire?) : Outcome    // null: no further fire, job becomes DONE
    data class Failed(val next: NextFire?, val retry: Boolean, val error: String?) : Outcome
    data class Skipped(val next: NextFire?) : Outcome       // misfire policy SKIP
    data object Released : Outcome                          // handed back before the handler ran: WAITING, unchanged
    data object Interrupted : Outcome                       // cut short: WAITING, and the fire counts as started
}
data class NextFire(val at: Instant)
```

Five role interfaces with 17 methods in total, each a single atomic operation. Every engine class depends only on the
role it uses (section 4.5), and a custom store either implements `TravakoStore` directly or assembles it from one small
class per role with Kotlin delegation, as `ExposedStore` does. The records (`JobRecord`, `NewJob`, `RunnerInfo`,
`PurgeResult`) are plain data classes; `JobFilter` comes from `travako-protocol`.

### 6.2 Contract

A store must guarantee, and the TCK verifies:

1. **Atomic claim.** For one job version, at most one `claimDue` call receives the claim, regardless of concurrent
   callers and store instances. On a claim the store sets `status=RUNNING`, `owner=runnerId`,
   `lease_until=now+leaseDuration`, `version=version+1`, and the returned `fence` equals the new version.
2. **Claimable means:** `status=WAITING AND next_fire_at <= now AND (handler IN request.handlers OR handler starts with
   any of request.handlerPrefixes) AND handler NOT IN request.excludeHandlers`. Expired leases are not claimable until
   `reclaimExpired` returns them to WAITING.
3. **Fencing.** `complete(claim, ...)` applies only if the row still has `owner=claim.runnerId`,
   `version=claim.fence` and the claim's `createdAt` (a job created again under the same key is another job). Otherwise it changes nothing and returns `false` (the lease was lost).
   It accepts any error text, and drops or replaces what it cannot store (PostgreSQL: NUL).
   `CompletedJob.apply` gives the new row, so a store only has to write it.
4. **Scheduled time is preserved while RUNNING.** `next_fire_at` keeps the fire time of the claimed run, so a reclaimed
   job is immediately due again.
5. **No overlap.** A RUNNING job is never returned by `claimDue`.
6. **`nextWakeAt`** is the earliest `next_fire_at` of a WAITING job (matching the same handler filter) strictly in the future,
   or null. It may be approximate but must never be later than the true value.
7. **`heartbeat`** sets `last_heartbeat` and extends `lease_until` for the runner's RUNNING jobs only. It returns
   `false`, and extends nothing, if the runner row is gone (the engine re-registers). **`runningOf`** returns key, version and
   `createdAt` of those rows in one read, without spec or params, so a damaged row cannot fail it.
   **`registerRunner`** releases the jobs of an id that has a runner row. Without a row it releases nothing: a running
   node whose row was removed registers again while its jobs still run.
8. **`reclaimExpired`** is idempotent and safe to run on every node at once. It counts every job it releases, also one
   that becomes PAUSED (rule 17).
9. **`now()`** is monotonic enough for lease math. A store should prefer a single clock for the whole cluster (the DB
   clock). It may throw when the store cannot be reached: a run that has started then uses the time it read at its
   start plus the time elapsed (section 8); claims and leases never do.
10. **`upsertJob`** never changes the state of a RUNNING job (status, owner, lease, version; see rule 15 below for its
    fire time). It may change schedule, handler, params and policies, which apply to the next fire. With `onConflict=KEEP` an existing row is returned
    untouched and `created=false`. With `onConflict=UPDATE_SPEC` only the spec changes (status, fire time and attempt
    stay), and an unknown key is left alone: nothing is created, `created=false`.
    With `keepParams`, a row that exists keeps the params it has at the time of the write; a new or repaired row
    gets the params of the spec. The start-up sync sets it for a declaration without params.
    Every `UPDATE` of a job that is not running raises `version` by one; so do pause, resume and `triggerNow`.
11. Every method is individually atomic. The engine never needs a transaction across calls.

**Rule 15, a schedule changed during a run wins** (rules 12 to 14 are in the store contract of spec 001). `upsertJob`
with `UPDATE`, or `updateSchedule`, and a schedule that differs from the running row's sets `next_fire_at` to the new first fire and `attempt`
to 0. `complete` sees that the row's `next_fire_at` is no longer the claim's and keeps it, whatever the outcome: the job
goes to WAITING at that time, or at `now` if it has passed. `Claim.job.nextFireAt` is the due time that was claimed, even
if the store reads the row again after the claim.

**Rule 16, a change of one part leaves the rest alone.** `updateSchedule` writes the schedule and the state that follows
from it: a job that is not running is due at `nextFireAt` with `attempt` 0 (a PAUSED one stays PAUSED, a DONE or FAILED
one becomes WAITING), and a running one follows rule 15. `updateParams` writes the params only. Neither creates a row;
both return `false` when there is none. The caller must not read a job and write its whole spec back.

**Rule 17, a requested pause applies however the run ends.** A release (`reclaimExpired`, `deregisterRunner`,
`registerRunner` of the same id) makes a job with a pause request PAUSED instead of WAITING, in the same update that
frees it. Claim, pause, resume and release clear the request, so that it pauses a job once.

**Rule 18.** `list` applies every criterion of the filter before its limit.

### 6.3 Writing a custom store

1. Depend on `travako-core-store`, and on `travako-core-tck` with test scope (`travako-core-store-memory` is not needed).
2. Implement `TravakoStore`, either as one class or as one small class per role combined with
   `class MyStore(...) : TravakoStore, JobStore by jobs, ClaimStore by claims, ...`. You may use any technology that can
   do a conditional write: SQL, MongoDB (`findOneAndUpdate`), DynamoDB (conditional `UpdateItem`), Redis (Lua).
3. Extend `TravakoStoreContract` and supply a factory plus a clock-advance hook:

   ```kotlin
   class MyStoreTest : TravakoStoreContract() {
       override fun newStore(clock: MutableClock): TravakoStore = MyStore(...)
   }
   ```

4. Pass the contract suite (about 60 tests, including a multi-threaded claim race) before use.
5. Register it: standalone via `.store(...)`, in Spring by exposing a `TravakoStore` bean (the starter backs off through
   `@ConditionalOnMissingBean`).

`TravakoStoreContract` composes one contract class per role (`JobStoreContract`, `ClaimStoreContract`,
`RunnerStoreContract`, `MaintenanceStoreContract`, `ClaimRaceContract`), so a single role can also be tested on its own.
`InMemoryStore` (reference implementation, used by the engine's own unit tests) is in `travako-core-store-memory`, not in the TCK.

### 6.4 Exposed implementation: reference SQL

All statements are portable (no `RETURNING`, no vendor-specific locking) so the same code runs on PostgreSQL, MySQL,
MariaDB, Oracle, SQL Server and H2.

**Purge** deletes finished jobs in batches of 1,000, one transaction each: it reads ids without locks and deletes by
primary key, repeating that the job is still finished and old.

**Updates of normal operation name their rows by primary key.** Claim, complete, heartbeat, release and reclaim put
`id` in their `WHERE`, never `cluster` or `job_key`. Found through a secondary index, a row is locked index first and
then row, or the other way round, depending on the statement and the plan, and MySQL answers two such statements with a
deadlock. A statement over several rows first reads their ids without locks (never `FOR UPDATE`), then updates
`WHERE id IN (...)`, 1,000 at most per statement, and repeats the conditions that must still hold.

**claimDue**, in three steps, none of which holds a lock between statements:

```sql
-- 1. candidates: due jobs, plus the next future one (gives nextWakeAt in the same round trip)
SELECT *
FROM travako_job
WHERE cluster = :cluster
  AND status = 'WAITING'
  AND (handler IN (:handlers) OR handler LIKE :prefix || '%')   -- one LIKE per prefix; omitted when none
  AND handler NOT IN (:excluded)                                -- omitted when empty
  AND job_key NOT IN (:quarantined)                             -- rows found damaged lately; omitted when none
ORDER BY next_fire_at, job_key
    FETCH FIRST :limit + 1 ROWS ONLY;
-- LIMIT on other dialects (Exposed's limit())

-- 2. for each candidate with next_fire_at <= now: try to win it
UPDATE travako_job
SET status      = 'RUNNING',
    owner       = :runner,
    lease_until = :now + :lease,
    version     = version + 1,
    updated_at  = :now
WHERE id = :id
  AND status = 'WAITING'
  AND version = :version
  AND next_fire_at = :nextFireAt     -- the fire time and handler that were read: a replaced job is not
  AND handler = :handler             -- claimed on a stale read
  AND created_at = :createdAt;
-- rows affected = 1  -> claimed (fence = version + 1)
-- rows affected = 0  -> another runner won; move on

-- 3. (only for the claimed ids) read the full rows with one SELECT ... WHERE id IN (...)
```

Writes that change the fire time or status of a WAITING row (`upsertJob` with `UPDATE`, `triggerNow`, pause and
resume) raise `version`, so a stale claim cannot win. A spec-only update keeps the version (store-spi rule 12) and is
covered by the `handler` condition.

**complete** (success, with a next fire):

```sql
UPDATE travako_job
SET status       = 'WAITING',
    owner        = NULL,
    lease_until  = NULL,
    next_fire_at = :next,
    last_fire_at = :scheduledAt,
    attempt      = 0,
    last_error   = NULL,
    updated_at   = :now
WHERE id = :id                       -- of the row read first, found by cluster and job_key
  AND owner = :runner
  AND version = :fence
  AND pause_requested = :read        -- if a pause request or another change landed meanwhile,
  AND updated_at = :readUpdatedAt    -- the row is read again and the update repeated
  AND created_at = :readCreatedAt
  AND next_fire_at = :readNextFireAt;
```

Failure with retry sets `attempt = attempt + 1` and `next_fire_at = now + backoff * attempt` (keeping `WAITING`).
Failure without retry on a recurring job moves to the next scheduled fire. Failure without retry on a `Once` job sets
`status = 'FAILED'`. A success with no next fire sets `status = 'DONE'`.

**heartbeat**:

```sql
UPDATE travako_runner
SET last_heartbeat = :now,
    state          = 'UP'
WHERE cluster = :cluster
  AND runner_id = :runner;
SELECT id
FROM travako_job
WHERE cluster = :cluster
  AND status = 'RUNNING'
  AND owner = :runner;
UPDATE travako_job
SET lease_until = :leaseUntil
WHERE id IN (:ids)
  AND status = 'RUNNING'
  AND owner = :runner;
```

The update is left out when the runner has no running jobs.

**reclaimExpired**:

```sql
SELECT id
FROM travako_job
WHERE cluster = :cluster
  AND status = 'RUNNING'
  AND lease_until < :now;
UPDATE travako_job
SET status      = 'WAITING',
    owner       = NULL,
    lease_until = NULL,
    version     = version + 1
WHERE id IN (:ids)
  AND status = 'RUNNING'
  AND lease_until < :now;
```

**now()**: the database time as epoch seconds with milliseconds, read with a dialect-specific query
(`TIMESTAMPDIFF(MICROSECOND, TIMESTAMP '1970-01-01 00:00:00', UTC_TIMESTAMP(3))` on MySQL, `DATEDIFF_BIG` on SQL Server (untested), `EXTRACT(EPOCH FROM clock_timestamp())` on PostgreSQL, arithmetic on
`SYS_EXTRACT_UTC(SYSTIMESTAMP)` on Oracle, `EXTRACT(EPOCH FROM CURRENT_TIMESTAMP(3))` on H2). A number has no zone, so
the JVM and session zones cannot shift it. It is cached with a monotonic offset for 1 second so that it does not become
a query per call. It never goes back by less than a second, which hides the measuring error. If the database clock is set
back by more, the store follows it and logs a WARN: jobs that were planned before then wait that much longer, as on any
clock that is set back, but no node takes the live leases of another for expired. Times are stored as epoch milliseconds, so the sub-millisecond part of an `Instant` is truncated on
write.

**The store never retries.** Every store call runs once, in one short transaction; a failure of any kind (connection
loss, deadlock or serialization rollback, lock wait timeout, constraint) surfaces once as a `StoreFailure`, and the
engine loops try again on their next beat (the poller backs off, the heartbeat, housekeeping and completion report the
error with `onStoreError` and go on). Exposed's own retry is off (`defaultMaxAttempts = 1`) and the store does not
replay a rolled-back transaction either, because a replay of a call whose commit did succeed (a lost reply) would see
"lost". After a failed claim update the claim *re-reads* the row of the candidate it tried (a read, not a retry): a row
that is RUNNING for this runner at the version after the one that call read is its own win and is returned. Calls of
one store object take turns for the claim.

**Damaged rows.** A row that cannot be read is quarantined (not claimed, not listed). Declaring the job again repairs
it by status: a RUNNING row (another node runs it) and a PAUSED row (an operator paused it) get their spec columns
back and keep state, owner, lease and version; a WAITING, DONE or FAILED row is rewritten as a new waiting job by
`UPDATE` and `KEEP` (which cannot keep what cannot be read), and spec only by `UPDATE_SPEC`.

Schema creation is **not** done by default (Liquibase owns it); see 9.4 for the optional `schema-mode`. `create` is safe
when several nodes start at once: the creation runs under a database lock (PostgreSQL advisory lock in the transaction of
the DDL, MySQL/MariaDB `GET_LOCK`, Oracle `DBMS_LOCK`, an in-JVM lock for H2), with a 30 s bound and a `StoreFailure` on
timeout, and is followed by the validate pass. Nothing is retried. On Oracle the lock is `DBMS_LOCK` named after the
schema; a user without `EXECUTE` on `SYS.DBMS_LOCK` creates without a lock and the store logs one WARN (store, database,
reason: concurrent first starts are then unprotected); grant it, or create the schema once.

## 7. Cluster protocol

### 7.1 Loops

Each runner runs exactly five coordination loops, on a small scheduler (one thread per loop) that is separate from the
worker pool:

| Loop            | Interval                                                                                          | Work                               |
|-----------------|---------------------------------------------------------------------------------------------------|------------------------------------|
| **Poller**      | adaptive: sleeps until `min(nextWakeAt, poll.max-interval)`, at least `poll.min-interval` (100ms) | `claimDue`, hand claims to workers |
| **Heartbeat**   | `heartbeat` (10s)                                                                                 | `heartbeat`, then wake the sweep   |
| **Lease sweep** | when woken by an answered heartbeat                                                               | stored-outcome retries, `runningOf`, `reclaimExpired` |
| **Lease watch** | `heartbeat / 10`                                                                                  | cancel runs, no store call (7.4)   |
| **Housekeeper** | `housekeeping.interval` (1h)                                                                      | `purge`                            |

Poller rules:

- Never asks for more claims than free worker slots (`limit = freeWorkers`, capped by `poll.batch-size`). With zero free
  slots it does not query at all.
- A local facade call that can create work (`schedule`, `triggerNow`, `resume`) wakes the poller immediately.
- If `claimDue` fails (database down), it backs off exponentially up to `poll.max-interval` and keeps trying. Running
  jobs are not affected.

### 7.2 Claim, run, complete

```mermaid
sequenceDiagram
    participant P as Poller (runner A)
    participant S as Store
    participant W as Worker (runner A)
    participant Q as Poller (runner B)
    P ->> S: claimDue(cluster, A, handlers, limit)
    Q ->> S: claimDue(cluster, B, handlers, limit)
    S -->> P: claim(job1, fence 7)
    S -->> Q: no claim (A won the UPDATE), nextWakeAt
    P ->> W: submit(claim)
    W ->> W: misfire check, run handler(ctx)
    W ->> S: complete(claim, Succeeded(next))
    S -->> W: true (still owner at fence 7)
    Note over S: job1 is WAITING, next_fire_at = next
```

Only the winning runner touches the job again. Losers do one SELECT and zero or a few failed UPDATEs, and only when they
happen to race on the same due job.

### 7.3 Job state machine

```mermaid
stateDiagram-v2
    [*] --> WAITING: schedule
    WAITING --> RUNNING: claimDue
    RUNNING --> WAITING: complete with next fire / retry / reclaimExpired / released
    RUNNING --> DONE: Once succeeded or no next fire
    RUNNING --> FAILED: Once failed after maxAttempts
    WAITING --> PAUSED: pause
    PAUSED --> WAITING: resume
    RUNNING --> PAUSED: pause (takes effect when the run ends or is released)
    DONE --> [*]: purge
    FAILED --> [*]: purge
    WAITING --> [*]: cancel
```

`pause` on a RUNNING job is recorded and applied when the run ends: by `complete`, or by the release of a node that
crashed or stopped (rule 17). The next state is `PAUSED` instead of `WAITING`.
`cancel` of a RUNNING job deletes the row; the running task's `complete` then returns `false` and the engine logs "job
removed during run".

### 7.4 Delivery guarantee

- **At-least-once.** A job may run more than once for the same `scheduledAt` if its runner crashed (or lost its lease)
  after the work was done but before `complete`.
- **Never concurrent for the same store state.** Fencing makes the stale owner's `complete` a no-op. A stale owner's
  *side effects* cannot be undone by the store: if the work is not idempotent, use `ctx.idempotencyKey` (stable across
  retries and reclaims) or `ctx.fence` (ordered across claims) in downstream writes.
- **Lost lease.** After each heartbeat the lease sweep reads the node's running rows once (`runningOf`); a run whose
  key, version and `createdAt` are not among them is cancelled and reported with `onLeaseLost`. The sweep has its own
  loop, so a slow read or a slow reclaim does not delay the next heartbeat.
- **Lease that cannot be renewed.** The lease watch cancels a run when no heartbeat has succeeded for
  `lease - heartbeat / 2`, counted from the later of the last good heartbeat and the claim request, on the node's
  monotonic clock. It makes no store call, so a hung database cannot stop it. A full outage, or a single node, cancels
  runs that no other node could take; the node cannot tell the difference.
- **Cut short.** A run stopped by shutdown, or one that read `isCancelled` as true (timeouts aside), completes with
  `Interrupted` and runs again. A run that never read the flag after a lost lease counts as succeeded or failed; the
  fence refuses the result if another node has taken the job.

### 7.5 Crash, recovery and shutdown

```mermaid
sequenceDiagram
    participant A as Runner A (crashes)
    participant S as Store
    participant B as Runner B
    A ->> S: claim job1 (lease 30s)
    Note over A: crash, no more heartbeats
    Note over S: lease_until passes
    B ->> S: heartbeat loop: reclaimExpired
    S -->> B: 1 job back to WAITING (next_fire_at unchanged, so already due)
    B ->> S: poller: claimDue
    S -->> B: claim(job1, fence+2)
    B ->> B: run again (attempt unchanged)
```

Worst-case recovery time is `lease + heartbeat` (40s with defaults). Lowering both shortens it at the cost of more
heartbeat traffic.

**Graceful shutdown** (`close()` or the Spring context closing):

1. Stop the poller (no new claims).
2. Wait up to `shutdown-timeout` (30s) for running jobs, while heartbeats continue.
3. Set `isCancelled` on jobs still running and interrupt their threads; wait briefly.
   A run cancelled this way is handed back (`Interrupted`) however it ends.
4. One `deregisterRunner` call marks the runner DOWN and releases any job it still owns back to WAITING (they re-run on
   another node immediately), or to PAUSED if a pause was requested.
5. Stop the scheduler threads and the worker pool.

A database that does not answer cannot hold up the shutdown: the poller, the background loops and the last store calls
(step 4 and outcomes not yet stored) are each waited for at most 5 s, or one `lease` if that is shorter, with a WARN.
A store call left behind may still finish later. A claim it returns after that is not run, and its lease expires. With a fixed
`runner-id` and a new engine started in the same process, a late `deregisterRunner` could release the jobs of the new
one; a socket timeout on the `DataSource` prevents that.

**Startup**: `registerRunner` is an upsert. Jobs left RUNNING by a previous process with the same runner id (an unclean
restart) are released in the same call, so they do not wait for the lease to expire. This needs the runner row of that
process, so never delete the row of a stopped node with a fixed `runner-id` by hand (`docs/troubleshooting.md`).

### 7.6 Mixed versions and handlers

`claimDue` filters by handler (exact names, class prefixes, minus excluded handlers). During a rolling deployment, a node
only claims jobs it knows how to run. A job whose handler no node can run stays WAITING and is reported by the
housekeeper log (`job X has no live handler`) and by a gauge. This replaces v3's failure mode, where an unresolvable
class threw on the claiming node.

Class handlers (`class:<FQCN>`) are claimed by prefix, because a node cannot list every class it could resolve. If the
`JobFactory` returns null for a claimed job, the engine:

1. completes the claim with `Released` (the job returns to WAITING unchanged, still due),
2. adds the handler to its local `excludeHandlers` for `class-handlers.negative-cache` (1 minute), so the same node does
   not claim it again in a loop,
3. logs a warning and fires `onHandlerMissing(handler)`.

Another node that has the class claims the job on its next poll.

### 7.7 Runtime job registration

```mermaid
sequenceDiagram
    participant App as Application on node A
    participant A as Engine A
    participant S as Store
    participant B as Engine B
    App ->> A: schedule(spec)
    A ->> S: upsertJob(spec)
    S -->> A: created
    A ->> A: wake poller
    A ->> S: claimDue
    B ->> S: claimDue (next poll, at most poll.max-interval later)
    Note over S: the first claim wins, the other node gets nothing
```

There is no event table: the row is the message. A node that was not running when the job was added sees it on its first
poll, so late joiners never miss a registration (v3's event handling could miss them).

## 8. Scheduling semantics

**Next fire**

- The engine computes `next` after a run and passes it to `complete`. Computation is pure and unit-tested with a fake
  clock.
- `Cron`: the first match strictly after `max(scheduledAt, now)` in the schedule's zone, converted to a UTC instant. DST
  gaps skip to the next valid time; overlaps fire once, except for expressions whose hour field accepts every hour:
  those follow real time and also fire in the repeated hour.
- `FixedRate`: `scheduledAt + k*period` for the smallest `k` that is after `now` (no catch-up burst).
- `FixedDelay`: `completionTime + delay`.
- `Once`: no next fire.
- A delay, period, backoff or timeout of more than 100 years counts as 100 years, so that no time overflows.
- First fire on `schedule()`: `Cron` the next match, `FixedRate`/`FixedDelay` `now + initialDelay`, `Once` `at`.

**Time of a run.** Each run reads the store time before its handler (`run.RunClock`). The misfire check, the next
fire and the retry backoff ask the store again; if it cannot answer, they use the first reading plus the time elapsed
on the monotonic clock, so an outage never changes an outcome. If the first reading fails, the handler is not called
and the claim is released. The node's wall clock is never used.

**Misfire.** A claim is a misfire if `now - scheduledAt > misfire-threshold` (default 30s). The worker applies the job's
policy:

- `FireNow` (default): run once now. The missed fires between are not replayed; the next fire is computed from now.
- `Skip`: do not run; call `complete(claim, Skipped(next))` with the next future fire.

A `FireNow` misfire that runs is reported with `onMisfire`; a `Skip` one with `onSkipped`.

A fire that was started and cut short is not a misfire, however late it is claimed again: `Interrupted`,
`reclaimExpired` and the runner release record `last_fire_at = next_fire_at` on a first try.

The row cannot say whether the handler was called, so a claimed fire counts as started. An overdue `Skip` job whose
node dies before it stores the skip is run by the next node. `Skip` also does not end a crash loop: a job that takes
its node down runs again after every reclaim, as a `FireNow` job does. Such a crash does not count as an attempt, so
`maxAttempts` does not end it either: the store cannot tell which of the jobs on a node killed it. Pause the job
([troubleshooting](../troubleshooting.md)); the pause holds even if it lands during a run (rule 17).

This replaces the separate v3 misfiring engine.

**Retries.** A run fails when the handler throws or times out (a run cut short is handed back instead, 7.4). If
`attempt < maxAttempts`, the job returns to WAITING with `next_fire_at = now + backoff * attempt` and `attempt + 1`.
When retries are exhausted: a recurring job moves to its next scheduled fire (attempt reset, failure reported through
the listener and kept in `last_error`); a `Once` job becomes `FAILED`.

**Timeout.** With `timeout` set, the engine interrupts the worker thread, sets `isCancelled`, and treats the run as
failed. Without a timeout, a running job keeps its lease for as long as the runner is alive (heartbeats continue). A
hung job on a healthy runner is therefore a user decision, made visible by `travako.jobs.running.duration`.

**Time zones.** All instants are stored in UTC. A cron schedule carries its zone (default UTC). The v3 behavior (JVM
default zone) is not reproduced; the migration needs the zone made explicit (section 15.3).

**Code-declared jobs.** Specs declared at startup (`JobSpec` beans in Spring, `.job(spec)` on the standalone builder)
are synced according to `arkitik.travako.sync`:

- `declared-wins` (default): upsert schedule, handler, policies; keep runtime state (paused flag, params set through the
  API when the declaration has no params).
- `create-only`: insert if missing, never touch an existing row (the database is the source of truth).
- `off`: no startup sync; jobs are created only through the facade.

In a cluster, the last node to start wins under `declared-wins`; keep declarations identical across nodes.

## 9. Data model

### 9.1 `travako_job`

| Column                     | Type              | Notes                                                    |
|----------------------------|-------------------|----------------------------------------------------------|
| `id`                       | `VARCHAR(36)` PK  | UUID                                                     |
| `cluster_name`             | `VARCHAR(100)`    | v3 `server_key`; not `cluster`, a reserved word on Oracle |
| `job_key`                  | `VARCHAR(190)`    | unique per cluster                                       |
| `handler`                  | `VARCHAR(190)`    | handler name                                             |
| `schedule_type`            | `VARCHAR(16)`     | `CRON`, `FIXED_RATE`, `FIXED_DELAY`, `ONCE`              |
| `schedule_expr`            | `VARCHAR(255)`    | cron expression, or the period/delay/instant in ISO-8601 |
| `schedule_zone`            | `VARCHAR(64)`     | for `CRON`; null otherwise                               |
| `initial_delay_ms`         | `BIGINT`          | null for CRON/ONCE                                       |
| `status`                   | `VARCHAR(16)`     | `WAITING`, `RUNNING`, `PAUSED`, `DONE`, `FAILED`         |
| `pause_requested`          | `SMALLINT`        | 0/1, applied when the run ends or is released; else 0     |
| `next_fire_at`             | `BIGINT` (epoch ms)| null when `DONE`/`FAILED`/`PAUSED` without a time        |
| `last_fire_at`             | `BIGINT` (epoch ms)       | Fire time of the last started run (7.3, misfire)         |
| `owner`                    | `VARCHAR(190)`    | runner id while `RUNNING`                                |
| `lease_until`              | `BIGINT` (epoch ms)       | while `RUNNING`                                          |
| `version`                  | `BIGINT`          | fencing token, +1 on every claim and reclaim             |
| `attempt`                  | `INT`             | current attempt within this fire                         |
| `max_attempts`             | `INT`             |                                                          |
| `backoff_ms`               | `BIGINT`          |                                                          |
| `timeout_ms`               | `BIGINT`          | null = no timeout                                        |
| `misfire_policy`           | `VARCHAR(16)`     | `FIRE_NOW`, `SKIP`                                       |
| `params`                   | `TEXT`/`CLOB`     | flat JSON object of strings                              |
| `last_error`               | `VARCHAR(1000)`   |                                                          |
| `created_at`, `updated_at` | `BIGINT` (epoch ms)|                                                          |

Constraints and indexes:

- `UNIQUE (cluster_name, job_key)`
- names are compared exactly (case, accents and trailing spaces count): on MySQL `cluster_name`, `job_key`, `handler`,
  `owner` and `runner_id` have the collation `utf8mb4_0900_bin`, on MariaDB `utf8mb4_nopad_bin`; the other databases
  compare exactly by default
- `INDEX (cluster_name, status, next_fire_at)` serves the claim query, and through its `(cluster_name, status)` prefix
  `reclaimExpired`, heartbeat lease extension and shutdown release, which read only the `RUNNING` rows
- no index on `lease_until` or `owner`: each lease renewal would rewrite it, and the `RUNNING` rows are at most the
  workers of all nodes

Compared with v3: the params table is gone (JSON column, no join and no N+1), keys are fewer and shorter, and every hot
query has an index.

### 9.2 `travako_runner`

| Column                         | Type           | Notes                          |
|--------------------------------|----------------|--------------------------------|
| `cluster_name`                 | `VARCHAR(100)` | PK part 1                      |
| `runner_id`                    | `VARCHAR(190)` | PK part 2                      |
| `host`                         | `VARCHAR(255)` | informational                  |
| `runner_state`                  | `VARCHAR(8)`   | `UP`, `DOWN`                   |
| `started_at`, `last_heartbeat` | `BIGINT` (epoch ms)|                                |
| `version`                      | `VARCHAR(32)`  | library version, informational |

Both key columns have the binary collation of 9.1 on MySQL and MariaDB.

This table is for observability and duplicate-id detection only. **Liveness of jobs does not depend on it**; it depends
on `lease_until` in `travako_job`. The v3 `travako_leader`, `travako_job_event`, `travako_runner_job_event_state` and
`travako_job_instance_param` tables have no equivalent.

### 9.3 Table prefix

One property, `arkitik.travako.store.exposed.table-prefix`, applies to the Exposed store; the Liquibase changelog uses
the same value through a single `travako.table-prefix` parameter documented next to it. There is no naming-strategy SPI.
Users needing different names (rare) can implement their own store.

### 9.4 Schema ownership

Liquibase (`travako-liquibase`) owns the schema. For tests and prototypes, `store.exposed.schema-mode` can be `none`
(default), `validate` (check that tables and columns exist, fail fast with a clear message) or `create` (run
`SchemaUtils.create` under a database lock, so that nodes starting together take turns; then validate; not for
production).

## 10. Configuration

Prefix: `arkitik.travako`. Every key except `cluster` has a default.

| Property                       | Default                                    | Meaning                                                                    |
|--------------------------------|--------------------------------------------|----------------------------------------------------------------------------|
| `cluster`                      | **required**                               | Name shared by all runners that run the same jobs (v3 `server-key`)        |
| `runner-id`                    | `<hostname>-<6 random chars>`              | One id per process, never shared on a host; fixed ids enable fast restart recovery |
| `workers`                      | `10`                                       | Worker threads for jobs                                                    |
| `poll.max-interval`            | `5s`                                       | Upper bound between polls (also the cross-node change latency)             |
| `poll.min-interval`            | `100ms`                                    | Lower bound (prevents hot loops)                                           |
| `poll.batch-size`              | `workers`                                  | Max claims per poll                                                        |
| `heartbeat`                    | `10s`                                      | Heartbeat and reclaim interval                                             |
| `lease`                        | `30s`                                      | Lease length; must be at least 3 times `heartbeat` (validated at startup)  |
| `shutdown-timeout`             | `30s`                                      | Grace period for running jobs                                              |
| `misfire-threshold`            | `30s`                                      | Lateness above which a claim counts as a misfire                           |
| `sync`                         | `declared-wins`                            | `declared-wins`, `create-only` or `off` (section 8)                        |
| `class-handlers.enabled`       | `true`                                     | Resolve class handlers (`class:<FQCN>`) through the `JobFactory`           |
| `class-handlers.instantiate-packages` | empty                               | Packages whose non-bean `Job` classes may be instantiated by reflection (Spring starter); empty means beans only |
| `class-handlers.negative-cache` | `1m`                                      | How long a node skips a class handler it could not resolve                 |
| `housekeeping.interval`        | `1h`                                       |                                                                            |
| `housekeeping.retain-done`     | `2d`                                       | How long `DONE`/`FAILED` jobs are kept (the same as the v3 default); `EngineConfig.retainDone` |
| `housekeeping.retain-runners`  | `1d`                                       | How long `DOWN` runners are kept; `EngineConfig.retainRunners`             |
| `store.exposed.table-prefix`   | none                                       |                                                                            |
| `store.exposed.schema-mode`    | `none`                                     | `none`, `validate`, `create`                                               |
| `store.exposed.datasource.*`   | reuse the application's `DataSource`       | Optional dedicated pool, bound through Spring's own `DataSourceProperties`; the store owns and closes it |
| `store.exposed.data-source-bean` | none                                     | Name of the `DataSource` bean to use when the application has several (spec 003) |
| `metrics.enabled`              | `true` when Micrometer is on the classpath |                                                                            |

A finished job is remembered only while the purging node declares it, or for `retain-done`: a purged row is created
again by the next start that declares it, and runs again. So:

- nodes of one cluster should declare the same jobs; a node without the declaration purges the row;
- a declaration that is removed and restored later finds its old row purged, and the job runs again;
- `scheduleIfAbsent` or `schedule` at startup is not a declaration. Declare a one-time job that must never run twice.

Removed v3 keys: `runner.duplication-detection` (duplicate ids are now rejected at start with a clear error unless the
same host restarts), `leader.*`, `runner.jobs-event`, `misfiring.*`, `cleanup.*` (replaced by per-job `Misfire` and
`housekeeping.*`), `naming-strategy.prefix`, `thread-pool.*` (use `workers`; Travako no longer borrows an application
`TaskScheduler`).

## 11. Observability

**Listener SPI**

```kotlin
interface TravakoListener {
    fun onClaimed(ctx: JobContext) {}
    fun onStarted(ctx: JobContext) {}
    fun onSucceeded(ctx: JobContext, took: Duration) {}
    fun onFailed(ctx: JobContext, error: Throwable, willRetry: Boolean) {}
    fun onSkipped(jobKey: String, scheduledAt: Instant) {}
    fun onMisfire(jobKey: String, scheduledAt: Instant) {}
    fun onLeaseLost(ctx: JobContext) {}
    fun onHandlerMissing(jobKey: String, handler: String) {}
    fun onStoreError(operation: String, error: Throwable) {}
}
```

All listeners are called through one class, `event.ListenerDispatcher`. An exception (`Exception`) from a listener is
caught and logged and the next listener is still called; it never affects scheduling.

**Micrometer** (starter, optional): `travako.jobs.executions` (timer; tags `handler`, `outcome` =
`success`/`retry`/`failure`), `travako.jobs.skipped` (counter), `travako.jobs.misfires` (counter, `onMisfire`), `travako.jobs.lease.lost` (counter, includes runs cancelled during a full outage), `travako.jobs.handler.missing` (counter),
`travako.workers.active` (gauge, derived from the listener events, so approximate), `travako.store.errors` (counter; tag
`operation`), `travako.jobs.orphaned` (gauge: WAITING jobs with no live handler, refreshed at most every 30 s; it stops at 1,000).
`travako.workers.queue` and `travako.poll.claimed` are not published: the listener SPI has no event for them (an engine
hook would be needed).

No meter is tagged with the job key: keys are unbounded, and a registry never releases a meter.

**Logging**: SLF4J. `ListenerDispatcher` logs every failed run and store error at WARN with its cause, a misfire skip at
INFO, and a claim and a success at DEBUG, with or without listeners. The node logs what it will run when it starts and
when it stops. While a job runs, the MDC carries `travako.job`, `travako.runner` and `travako.fence`, and the worker
thread's name ends with the job key. The messages and how to read them: [troubleshooting](../troubleshooting.md).

## 12. Failure modes

| Failure                                           | v4 behavior                                                                                                                                                                                                                                                |
|---------------------------------------------------|------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| Runner process crashes                            | Its jobs' leases expire (≤ `lease`), `reclaimExpired` returns them to WAITING within one more `heartbeat`, another runner claims them. Recovery ≤ 40s with defaults.                                                                                       |
| Runner exits cleanly                              | `deregisterRunner` releases its jobs at once.                                                                                                                                                                                                              |
| Database unavailable                              | Poller and heartbeat back off and retry; running jobs continue. If the outage outlasts the lease, jobs are reclaimed elsewhere on recovery and the original run's `complete` fails (fenced), so a job can run twice (at-least-once). A run that ends during the outage keeps its outcome (section 8). `onStoreError` fires. |
| Network partition (runner alive, cannot reach DB) | Same as above. The runner sets `isCancelled` on running jobs when no heartbeat has succeeded for `lease - heartbeat / 2` (7.4). After a host suspend this can be late by up to that long.                                                                |
| Clock skew between nodes                          | Not a factor: all lease and due-time comparisons use `store.now()` (DB clock). The in-memory store uses an injected `Clock`.                                                                                                                               |
| Job runs longer than `lease`                      | Fine while the runner is alive: heartbeats keep extending the lease. Use `timeout` to bound it.                                                                                                                                                            |
| Job throws                                        | Retried per `maxAttempts`/`backoff`; otherwise next scheduled fire (recurring) or `FAILED` (`Once`).                                                                                                                                                       |
| Handler missing on all nodes                      | Jobs stay WAITING, reported by the orphan gauge and the housekeeper log.                                                                                                                                                                                   |
| Handler missing on this node only                 | This node never claims the job; another does.                                                                                                                                                                                                              |
| Class handler claimed but not resolvable on this node | The claim is released unchanged, the handler is excluded locally for 1 minute (`class-handlers.negative-cache`), `onHandlerMissing` fires; another node with the class claims it. |
| Two processes with the same `runner-id`           | On two hosts: detected at registration while the other is UP and heartbeating (start fails with an explicit error). On one host it cannot be told from a restart and is allowed: the second process releases the jobs of the first, so they run twice. A machine whose name cannot be resolved counts as a host of its own. |
| Many due jobs at once (thundering herd)           | Bounded by free worker slots and `batch-size`; the remainder stays WAITING and is claimed by other runners or on the next poll.                                                                                                                            |
| Heavy backlog after a long outage                 | `FireNow` coalesces missed fires into one run per job; `Skip` drops them.                                                                                                                                                                                  |
| Cancel/pause during a run                         | Applied when the run completes or is released (`pause`) or makes `complete` return `false` (`cancel`).                                                                                                                                                                    |

## 13. Performance and footprint targets

These are design targets to validate in the benchmark phase of the roadmap, not measurements.

| Measure                                    | v3 (from the code)                                                                                                     | v4 target                                                              |
|--------------------------------------------|------------------------------------------------------------------------------------------------------------------------|------------------------------------------------------------------------|
| Idle DB statements per node per minute     | about 35–40 (heartbeat read+update every 5s, availability every 10s, events/assignee/switch/recovery on 30–60s timers) | about 24 (poll 12 + heartbeat 12)                                      |
| DB statements per job fire (whole cluster) | N UPDATEs (one per node) plus 2 more on the owner                                                                      | about 2 on the winner, plus failed claim UPDATEs only under contention |
| Change latency across nodes                | up to 30s                                                                                                              | up to `poll.max-interval` (5s)                                         |
| Recovery of a crashed node's jobs          | `jobsAssignee` plus recovery loops, up to about 2 minutes                                                              | at most `lease + heartbeat` (40s)                                      |
| Core dependencies                          | Spring, radix, Exposed                                                                                                 | kotlin-stdlib, slf4j-api                                               |
| Modules / main LOC | 65 POMs / about 9,300 | 7 jars / about 3,000 |
| Threads per node                           | 10 shared (coordination plus jobs)                                                                                     | 2 coordination plus `workers`                                          |

## 14. Testing strategy

Version 3 has no tests. v4 requires:

1. **Engine unit tests** (no database): `InMemoryStore` plus an injectable `Clock`. Cover schedule math (cron across DST
   and month ends, fixed rate/delay), misfire policies, retry/backoff, poller wake-up logic, runtime handler registration and the class-handler negative cache, graceful shutdown, lease
   loss. A deterministic scheduler abstraction avoids real sleeps.
2. **Store contract suite (`travako-core-tck`)**: about 60 tests, run against `InMemoryStore` and against the Exposed store on H2
   (fast, in CI) and PostgreSQL, MySQL and Oracle through Testcontainers (a CI matrix, nightly for Oracle). Includes a
   multi-threaded race: N threads and M stores claim the same job set and every job must be claimed exactly once.
3. **Multi-runner tests**: 3 engines against one store, with kill-and-restart: assert at-least-once, no overlap,
   recovery time within bounds.
4. **Starter tests**: `ApplicationContextRunner` for auto-configuration (backing off for a custom store, property
   validation such as `lease >= 3 * heartbeat`).
5. **Migration test**: build a v3 schema with representative data (cron and duration jobs, params, RUNNING and DONE
   rows), run the Liquibase migration, load the result with the v4 engine, and assert that schedules and params survive.
6. **Benchmarks** (JMH or a simple harness): claim throughput and idle statement counts versus the targets in
   section 13.
7. **Architecture checks**: detekt, Maven Enforcer and ArchUnit run in `mvn verify` and fail the build (section 4.6).
   Every production class has one test class of the same name in the same package (rule 11).

## 15. Migration from v3

v4 is a breaking release with an upgrade path for data, not for source code.

### 15.1 API mapping

| v3                                                               | v4                                                                         |
|------------------------------------------------------------------|----------------------------------------------------------------------------|
| `JobInstanceBean` (`@Bean`, `trigger`, `runJob()`)               | `Job` bean (`run(ctx)`) plus a `JobSpec` bean for the schedule              |
| `StatefulTravakoJob.executeJob(data): TravakoJobExecutionResult` | `Job.run(ctx)`; throw for failure                                          |
| `TravakoJobExecutionData`                                        | `JobContext`                                                               |
| `JobInstancesRegistry.registerJob { ... }`                       | `Travako.schedule(jobSpec(...) { ... })`, or `scheduleIfAbsent`            |
| `unregisterJob`, `updateJobParams`, `updateJobTrigger`, `jobRegistered` | `cancel`, `updateParams`, `reschedule`, `get(key) != null`           |
| Spring `CronTrigger`                                             | `Schedule.Cron(expr, zone)` (zone is now explicit)                         |
| Spring `PeriodicTrigger` (v3 never set fixed rate: fixed delay)  | `Schedule.FixedDelay`; `FixedRate` only for a deliberate rate              |
| `singleRun` / `oneTime()`                                        | `Schedule.Once` (retry bounded by `maxAttempts`, then `FAILED`)            |
| `server-key`                                                     | `cluster`                                                                  |
| `TravakoJobInstanceProvider`, `JobInstancesSource`               | `JobFactory` and handler registration (section 5.8)                        |
| `travako-starter-spring-exposed-default` / `-custom`             | `travako-starter-spring` with or without `store.exposed.datasource.*`      |
| `travako-starter-processor`, `travako-engine-*`                  | `travako-engine`, brought in by `travako-starter-spring`                   |

### 15.2 Upgrade steps

1. Port the job classes to the v4 API: implement `Job` (v3's `JobInstanceBean` and `StatefulTravakoJob` no longer
   exist) and keep the class names. Migrated rows reference them as `class:<FQCN>` handlers (15.3), which the starter
   resolves to your `Job` beans. Declare schedules as `JobSpec` beans, or leave them in the database.
2. **Stop all v3 nodes.** Rolling upgrades across the major version are not supported, because v3 and v4 nodes would not
   coordinate.
3. Use the right table prefix: v3 put an underscore after its prefix (the v3 setting `app` gave `app_travako_job_instance`),
   so give `app_` to `travako.table-prefix` and `table-prefix` (15.3).
4. Run the Liquibase changelog (15.3) with `travako.zone` set. It reads the v3 tables as released and never changes them.
5. Start the v4 nodes. Optionally run the changelog again with `travako.drop-v3=true` to remove the old tables.

### 15.3 Liquibase changesets (travako-liquibase)

The master changelog reads the v3 tables **as released** (v2.4.5 and v3.0.3, taken from the Exposed table classes of
those tags): the cluster is in `travako_server` and each job points to it by `server_uuid`, and the reader joins the two.
It never changes a v3 table. The first change set checks the zone, the prefix and the layout before anything is
created, so a refusal changes nothing; with a zone or a prefix set, no v3 job table of the name is a refusal too (unless
`travako.new-install=true`), and a v3 job table under another prefix than the one given is a refusal always, so that a
wrong prefix cannot migrate nothing. The migrate change set has a checksum that does not depend on its parameters, so a
later run with other or no parameters passes Liquibase's validation.

1. Create `travako_job` and `travako_runner` (section 9) with their indexes. The names differ from v3's, so both sets
   can exist side by side.
2. Copy jobs. Mapping:
    - `server_key` (from `travako_server`) to `cluster`, `job_key` to `job_key`, `job_class_name` to `handler` as `class:<job_class_name>`.
    - `job_trigger_type = CRON` becomes `schedule_type = CRON` with `schedule_expr = job_trigger` and
      `schedule_zone = ${travako.zone}`; `DURATION` (stored as `<millis>ms`) becomes `FIXED_DELAY`, with the period in
      ISO-8601 (owner decision D8: v3 built `PeriodicTrigger` without fixed rate, so it ran with a fixed delay).
    - `single_run = true` becomes `ONCE`, using `next_execution_time` as the instant.
    - Status: `WAITING` and `DOWN` become `WAITING`; `RUNNING` becomes `WAITING` with `next_fire_at = now` (all v3 nodes
      are stopped); `DONE` stays `DONE`.
    - `next_execution_time` (a local time) is converted to UTC using `${travako.zone}`, the v3 JVM default zone (the
      migration refuses to run without it); a null value (for rows that were RUNNING) becomes `now`.
3. Fold `travako_job_instance_param` into `params` JSON. This is dialect-specific aggregation, so it is done by one
   `customChange` (`MigrateV3Jobs`) shipped in `travako-liquibase`, in batches that commit one by one. A job that
   already exists in v4 is left as it is, so re-running (also after a failure) adds only what is missing; ids are
   deterministic (a name-based UUID of cluster and key). A job that cannot be carried over (a key or handler over 190
   characters, a cluster over 100, params over 65,535 bytes, an unknown status or trigger) is skipped and reported,
   never cut. The report goes to the Liquibase log and, with `travako.report-file`, to a file.
4. (Only with the parameter `travako.drop-v3=true`; undefined by default. A context would not keep it off, because a run
   without contexts runs every change set) drop the v3 tables, referencing tables first (without
   `cascadeConstraints`, so that a foreign key of the operator is never removed): `travako_runner_job_event_state`, `travako_job_event`, `travako_job_instance_param`,
   `travako_leader`, `travako_job_instance`, `travako_scheduler_runner`, `travako_server`. A guard that runs
   with every run (`runAlways`, so it also runs in the later run that drops) stops before any drop when a table that is
   not a v3 table has a foreign key to a v3 table.

Table prefix: the same `travako.table-prefix` parameter is applied to the v3 names (read) and the v4 names (written),
as it is: v3 itself puts an underscore after its prefix, so the v3 prefix `app` is given as `app_`.

### 15.4 Behavior changes to document in the release notes

- Cron expressions default to UTC rather than the JVM zone.
- Missed fires are coalesced (`FireNow`) instead of all being replayed.
- One-time jobs now stop after `maxAttempts` instead of retrying forever.
- Jobs can no longer overlap.
- Spring `Trigger` types other than cron and periodic are not supported (they never worked).
- Cron syntax: the built-in parser supports numbers, ranges, lists, steps, names and `?`; the Spring 6.1 extensions
  (`L`, `W`, `#`, macros such as `@daily`) are not supported in 4.0 (see section 17).

## 16. Implementation roadmap

| Phase | Deliverable                                                                                                                                                  | Exit criteria                                                                          |
|-------|--------------------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------|
| 1     | The build rules first (detekt config, Enforcer rules, ArchUnit tests, `explicitApi`), then remove the v3 child modules (so the reused aggregator names are free); `travako-protocol`, `travako-core-store`, `travako-engine`, schedule/cron implementation | A deliberately oversized class or a forbidden import fails `mvn verify`; engine unit tests green on `InMemoryStore`; a single-process demo schedules jobs |
| 2     | `travako-core-store-exposed`, `travako-core-tck`                                                                                                                   | TCK green on H2, PostgreSQL, MySQL, Oracle; claim race test passes                     |
| 3     | `travako-starter-spring` (bean discovery for `Job` and `JobSpec`, class-handler factory, Micrometer), `samples/` replacing `travako-deploy`                  | `ApplicationContextRunner` tests; the sample app runs with 3 instances                 |
| 4     | `travako-liquibase` v4 changelog and migration, upgrade guide, README rewrite                                                                                | Migration test on a populated v3 schema                                                |
| 5     | Benchmarks against the section 13 targets; remove the `travako-deploy` module; release 4.0.0                                                                 | Reactor builds with 7 jars and 2 aggregator POMs; benchmark report; release notes 15.4 |

Phases 1 and 2 can overlap once the SPI is frozen. The SPI is the contract the rest depends on, so it should be reviewed
and frozen first. Because v4 reuses the v3 aggregator names, phase 1 starts by deleting the v3 children: the v4 branch
does not build the old modules alongside the new ones.

## 17. Open questions

1. **Cron parser.** Build a small Spring-compatible parser (no dependency, the current plan) or depend on a library such
   as cron-utils? The built-in route keeps the core dependency-free but lacks `L`/`W`/`#`.
2. **Run history.** Keep only `last_fire_at` and `last_error` on the job row (the current plan), or add an optional
   `travako_job_run` table behind a listener for audit and UI use?
3. **Lease defaults.** 10s heartbeat and 30s lease balance recovery time and traffic; high-latency databases may want
   larger values. Do we want automatic scaling from measured round-trip time?
4. **Params type.** `Map<String, String>` matches v3; typed or JSON params would be friendlier but widen the SPI.
5. **Multi-cluster runners.** Should one process be able to serve several clusters (several `cluster` names)? The SPI
   already takes `cluster` per call, so this is mostly an engine and starter question.
6. **Kotlin coroutines.** Allow `suspend fun run` handlers on a coroutine dispatcher as an optional module, or keep the
   core blocking-only?
7. **Class-handler security.** `class:` handlers let a row in a shared table choose which class runs. The factory accepts
   only `Job` subtypes and instantiates only allow-listed packages (beans only by default). Is that enough, or should
   class handlers be opt-in (`class-handlers.enabled=false` by default)?
8. **Numeric limits.** The limits in rule 2 (150-line classes, 20-line functions, 4 parameters) are defaults, not
   measured values. Are they right, or should they be tuned after phase 1?
