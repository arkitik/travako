# Implementation Plan: Scheduler Engine

**Branch**: `001-scheduler-engine` (spec directory name; work stays on `feature/v4-remove-server-domain` until a feature branch is created) | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)

## Summary

Build the framework-free core of Travako v4: the job contract (`travako-protocol`), the store contract with its role
interfaces (`travako-core-store`), the contract test suite with an in-memory store and a controllable clock
(`travako-core-tck`), and the scheduling engine (`travako-engine`). The engine is leaderless: every node polls for due
jobs, claims them with one atomic store operation that carries a lease and a fencing version, runs them on a bounded
worker pool, and completes them with a fenced outcome. A crashed node's jobs return after the lease expires. The same
change introduces the build rules (detekt, Maven Enforcer, ArchUnit, explicit API mode) that keep the code base inside
the constitution's structure limits.

The technical source is `docs/design/v4-design.md` (sections 4 to 8). Research on tooling and engine choices is in
[research.md](./research.md).

## Technical Context

**Language/Version**: Kotlin 2.3.20 (already in the root POM), JVM 21 (`java.version` 21)

**Primary Dependencies**: `travako-protocol`: none. `travako-core-store`: `travako-protocol`. `travako-engine`:
`travako-protocol`, `travako-core-store`, kotlin-stdlib, `slf4j-api`. `travako-core-tck`: `travako-core-store`, JUnit 5.
No Spring, Exposed, JDBC or radix in any of the four modules (constitution III).

**Storage**: None in this feature. `InMemoryStore` (in `travako-core-tck`) is the only store; the database store is
spec 002.

**Testing**: JUnit 5 with `kotlin-test-junit5` (already in the root POM), ArchUnit 1.5.1, `slf4j-simple` for test
logging. No mocking library; fakes only (`InMemoryStore`, `MutableClock`, a manual scheduler).

**Target Platform**: JVM 21 library, used from Kotlin and Java.

**Project Type**: Library; Maven multi-module (four of the seven jar modules).

**Performance Goals**: An idle node makes at most 25 store requests per minute (spec SC-005); crashed-node jobs run
elsewhere within 40 s, and within 5 s of a normal shutdown (SC-003); a job created at runtime runs within 10 s of its due
moment (SC-004); the poller never queries when all workers are busy.

**Constraints**: Classes at most 150 lines, functions at most 20 lines, at most 4 parameters (data carriers exempt),
complexity at most 8, nesting at most 3, at most 10 functions per class, at most 3 returns; engine runtime
dependencies limited to the standard library and SLF4J; `internal` by default with `explicitApi()`; no annotations
or annotation processing.

**Scale/Scope**: Verified with 3 nodes and 100 jobs over a simulated hour, and 8 callers against 1,000 due jobs in the
claim race test. About 40 production classes across the four modules (the `travako-core-store-exposed` and
`travako-starter-spring` classes of design section 4.5 belong to specs 002 and 003).

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.*

Checked against `.specify/memory/constitution.md` version 1.0.1.

| Principle / rule                                  | Status | How the plan complies                                                                                                                                                                                       |
|---------------------------------------------------|--------|-------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| I. Single responsibility, small units             | Pass   | Class inventory in the structure below gives each class one responsibility; limits are enforced by detekt (research R1, R2). Data carriers (`JobSpec`, `ClaimRequest`, records) use the exemption added in 1.0.1. |
| II. Two layers, few interfaces, `internal` default | Pass   | Engine calls store roles directly; interfaces only for the public API, the five store roles, `Job`, `JobFactory`, `Loop`; `explicitApi()` strict (R4); forbidden names enforced by `ClassNaming`.             |
| III. Framework-free core                          | Pass   | The four modules have no Spring, Exposed, JDBC or radix; Enforcer bans them, ArchUnit checks the code (R3). No annotations.                                                                                |
| IV. Correct under failure by construction         | Pass   | Contract rules 1 to 11 (contracts/store-spi.md) and engine behaviour from design section 7; `StoreClock` is the only time source (R8); no lock or transaction spans job code.                              |
| V. Test-first, contract-verified                  | Pass   | One test per class with behaviour; contract suite per store role; engine tests use `InMemoryStore`, `MutableClock` and a manual scheduler (R6, R7); a multi-thread claim race test and a multi-engine crash test. |
| Technology and structure constraints              | Pass   | Kotlin/JVM 21/Maven; module and package names from design 4.1 and 4.5; sources in `src/main/kotlin` and `src/test/kotlin`; engine dependencies limited to stdlib and SLF4J.                                  |
| Workflow gates (`mvn verify` enforcement)         | Pass   | Build rules are the first tasks; exit criterion is that a deliberate violation fails `mvn verify`.                                                                                                           |

**Gate result**: Passed, after one PATCH amendment made during this plan (constitution 1.0.0 to 1.0.1): the 4-parameter
limit conflicted with data carriers such as `JobSpec` (8 fields) and `ClaimRequest` (7), and "one test class per
production class" has no meaning for interfaces and plain data holders. Both are recorded under Complexity Tracking.

**Re-check after design (Phase 1)**: Pass. The data model and contracts introduce no new layer, no interface beyond the
list above, and no dependency outside the allowed set.

## Project Structure

### Documentation (this feature)

```text
specs/001-scheduler-engine/
├── spec.md              # Feature specification (what and why)
├── plan.md              # This file
├── research.md          # Phase 0: tooling and engine decisions
├── data-model.md        # Phase 1: entities, fields, validation, state transitions
├── quickstart.md        # Phase 1: how to build, run and validate the feature
├── contracts/           # Phase 1: public API, store SPI, engine builder
│   ├── protocol-api.md
│   ├── store-spi.md
│   └── engine-builder.md
├── checklists/
│   └── requirements.md  # Spec quality checklist
└── tasks.md             # Phase 2 (/speckit-tasks, not created here)
```

### Source Code (repository root)

```text
pom.xml                                   # root: v4 modules only; pluginManagement (Kotlin, enforcer, antrun/detekt, surefire)
config/detekt/detekt.yml                  # limits of constitution Principle I; naming rule

travako-protocol/                         # io.arkitik.travako           (no dependencies)
├── pom.xml
└── src/
    ├── main/kotlin/io/arkitik/travako/
    │   ├── Job.kt  JobContext.kt  Schedule.kt  JobSpec.kt  JobSpecDsl.kt
    │   ├── Travako.kt  JobView.kt  JobStatus.kt  JobFilter.kt  TravakoListener.kt
    │   └── TravakoException.kt           # TravakoException, InvalidJobSpec, StoreFailure
    └── test/kotlin/io/arkitik/travako/   # JobSpecTest, ScheduleTest, JobSpecDslTest, PackageRulesTest (no framework classes)

travako-core/                             # aggregator POM
├── travako-core-store/                   # io.arkitik.travako.store     (depends on travako-protocol)
│   └── src/main/kotlin/io/arkitik/travako/store/
│       ├── StoreClock.kt  RunnerStore.kt  JobStore.kt  ClaimStore.kt  MaintenanceStore.kt  TravakoStore.kt
│       └── JobRecord.kt  NewJob.kt  UpsertResult.kt  ClaimRequest.kt  ClaimResult.kt  Claim.kt
│           Outcome.kt  NextFire.kt  RunnerInfo.kt  HeartbeatResult.kt  PurgeResult.kt
└── travako-core-tck/                     # io.arkitik.travako.store.tck (depends on travako-core-store, JUnit 5)
    └── src/main/kotlin/io/arkitik/travako/store/tck/
        ├── JobStoreContract.kt  ClaimStoreContract.kt  RunnerStoreContract.kt  MaintenanceStoreContract.kt  JobSpecUpdateContract.kt  InterruptedContract.kt  RescheduleContract.kt  JobChangeContract.kt  JobChangeRaceContract.kt  PauseReleaseContract.kt
        ├── ClaimRaceContract.kt  TravakoStoreContract.kt
        ├── InMemoryStore.kt  InMemoryJobStore.kt  JobChange.kt  InMemoryClaimStore.kt  InMemoryRunnerStore.kt
        ├── InMemoryMaintenanceStore.kt  InMemoryState.kt  MutableClock.kt
    └── src/test/kotlin/io/arkitik/travako/store/tck/
        └── InMemoryStoreContractTest.kt  # runs the contract suite against InMemoryStore

travako-engine/                           # io.arkitik.travako.engine    (protocol, core-store, kotlin-stdlib, slf4j-api)
├── pom.xml
└── src/
    ├── main/kotlin/io/arkitik/travako/engine/
    │   ├── TravakoEngine.kt  EngineBuilder.kt  EngineConfig.kt  EngineSettings.kt  EngineWiring.kt  TravakoRuntime.kt
    │   ├── TravakoFacade.kt  JobAdmin.kt  DeclaredJobSync.kt  HostName.kt
    │   ├── loop/      Loop.kt  LoopScheduler.kt  TaskScheduler.kt  PollLoop.kt  HeartbeatLoop.kt  HousekeepingLoop.kt
    │   │              PollWakeup.kt  RunningWork.kt  LeaseWatch.kt  LeaseSweep.kt
    │   ├── run/       WorkerPool.kt  JobRunner.kt  RunExecutor.kt  MisfireCheck.kt  OutcomeFactory.kt  Backoff.kt
    │   │              TimeoutWatch.kt  RunningJobs.kt  RunContext.kt  Completions.kt  RunClock.kt
    │   ├── event/     ListenerDispatcher.kt
    │   ├── handler/   HandlerRegistry.kt  JobResolver.kt  JobFactory.kt  ClassHandlers.kt  MissingHandlerCache.kt
    │   └── schedule/  NextFireCalculator.kt  CronNextFire.kt  FixedRateNextFire.kt  FixedDelayNextFire.kt
    │                  OnceNextFire.kt  CronParser.kt  CronField.kt  CronExpression.kt  FirstFire.kt  LongestWait.kt
    └── test/
        ├── kotlin/io/arkitik/travako/engine/   # one test class per class with behaviour, ManualScheduler, PackageRulesTest,
        │                                       # MultiEngineTest (3 engines, kill and restart), RuntimeRegistrationTest
        └── (JavaSmokeTest.java sits in the same kotlin test tree: the root POM sets testSourceDirectory to
             src/test/kotlin, and javac compiles the .java file from there)
```

**Structure Decision**: Four of the design's seven jar modules (section 4.1), with exactly the packages and classes of
section 4.5; no extra layers. `config/detekt/` is the only new top-level directory. The modules of specs 002 to 004
(`travako-core-store-exposed`, `travako-starter-spring`, `travako-liquibase`) are not touched here, and the v3 child modules are
removed in the first change set so the reused aggregator names are free.

## Delivery order

1. **Build rules and spike**: root POM rework, detekt/Enforcer/ArchUnit/explicit-API wiring, a deliberate-violation
   check (research R1 to R5).
2. **Protocol and store contract**: records and interfaces with their unit tests.
3. **Contract suite and in-memory store**: the suite first, then the store that passes it.
4. **Engine core**: schedule math and cron, handler registry, run path, then loops, runtime and facade.
5. **Runtime registration, class handlers, shutdown, listener events.**
6. **Multi-engine and Java smoke tests; quickstart validation.**

## Complexity Tracking

> Fill ONLY if Constitution Check has violations that must be justified

| Violation                                                          | Why Needed                                                                                                                                       | Simpler Alternative Rejected Because                                                                                             |
|--------------------------------------------------------------------|--------------------------------------------------------------------------------------------------------------------------------------------------|----------------------------------------------------------------------------------------------------------------------------------|
| Data carriers with more than 4 fields (`JobSpec`, `ClaimRequest`, `JobRecord`) | They are plain values that mirror the design; splitting them into nested groups only to meet a parameter count makes call sites harder to read. | Forcing 4 parameters would add wrapper types with no behaviour. Resolved by the constitution 1.0.1 exemption for data carriers.  |
| `travako-core-tck` keeps JUnit in its main scope                    | It is a published test-support artifact: other teams depend on it to test their stores.                                                          | Putting it in test scope would make the contract suite unusable outside this repository.                                         |
