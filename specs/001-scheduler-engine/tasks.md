# Tasks: Scheduler Engine

**Input**: Design documents in `specs/001-scheduler-engine/` (plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md)

**Prerequisites**: plan.md, spec.md. Constitution: `.specify/memory/constitution.md` 1.0.1.

**Tests**: INCLUDED. Constitution Principle V requires a test class per class with behaviour, written before or with the
class. Within each story, tests come first and MUST fail before the implementation exists.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel (different files, no dependency on an unfinished task)
- **[Story]**: US1 to US8 from spec.md; none for Setup, Foundational and Polish
- Field constraints are cited as `data-model.md Entity.field` and are not restated here.
- Paths: `P` = `io/arkitik/travako`. Module dirs: `travako-protocol/`, `travako-core/travako-core-store/`,
  `travako-core/travako-core-tck/`, `travako-engine/`. Source in `src/main/kotlin`, tests in `src/test/kotlin`.

---

## Phase 1: Setup and build rules (spike first)

**Purpose** (the build rules are P3 in spec User Story 8 but are built first on purpose, because the constitution requires them to guard every later class): new module skeleton and the rules that keep the code inside the constitution. Spike results settle the
**unconfirmed** items of research.md (R1 to R5).

- [X] T001 Replace the v3 module tree in the root `pom.xml` `<modules>` (research R13): delete the contents of v3 `travako-core`, `travako-starter`, `travako-engine` and `travako-protocol` (the v4 modules reuse these names and are created in T002); delete `travako-plugin` (it holds only `travako-plugin-naming-strategy`; v4 has no naming-strategy SPI, the table prefix is a store setting, design 9.3); keep `travako-liquibase` unchanged. `travako-deploy` is not in the root `<modules>` and depends on removed v3 modules, so leave it out of the build until spec 003 replaces it (record this in its `pom.xml` as a comment). Drop the Spring, kapt and radix management that the four modules must not inherit
- [X] T002 Create the aggregator `travako-core/pom.xml` and the module POMs `travako-protocol/pom.xml`, `travako-core/travako-core-store/pom.xml`, `travako-core/travako-core-tck/pom.xml`, `travako-engine/pom.xml` with the dependencies of plan.md Technical Context
- [X] T003 Spike: add `-Xexplicit-api=strict` through kotlin-maven-plugin `<args>` in `pluginManagement` of the root `pom.xml`; compile a class without a visibility modifier and confirm the build fails (research R4); record the result in research.md R4
- [X] T004 Spike: wire `dev.detekt:detekt-cli` via maven-antrun-plugin (verify phase, `failonerror`) in the root `pom.xml`; confirm it parses this code base and that the rule keys of research R2 exist; if not, switch to 1.23.8 and update research.md R1 and R2
- [X] T005 Create `config/detekt/detekt.yml` with the limits of constitution Principle I (settings table in research R2) and the forbidden-name `ClassNaming` pattern
- [X] T006 [P] Add `maven-enforcer-plugin` 3.7.0 `bannedDependencies` (`org.springframework`, `org.jetbrains.exposed`, radix groups) to the four module POMs (research R3)
- [X] T007 [P] Add ArchUnit 1.5.1 and slf4j-simple as test dependencies, and a shared `PackageRulesTest` per module: `travako-protocol/src/test/kotlin/P/PackageRulesTest.kt`, `travako-core/travako-core-store/src/test/kotlin/P/store/PackageRulesTest.kt`, `travako-engine/src/test/kotlin/P/engine/PackageRulesTest.kt` (no framework imports, no package cycles, `engine.loop` independent of `engine.run`)
- [X] T008 Verify the rules by deliberate violation (quickstart step 1: oversized class, `FooManager`, Spring import, package cycle); each MUST fail `mvn verify`, then revert; `mvn -q verify` on the clean tree MUST pass
- [X] T009 [P] Update `docs/design/v4-design.md` section 4.6 to the detekt / Enforcer / ArchUnit split decided in research R3

**Checkpoint**: `mvn -q verify` passes on an empty skeleton, and every rule is proven to fail on a violation.

---

## Phase 2: Foundational (blocks all user stories)

**Purpose**: the shared contract types. Nothing here has behaviour beyond validation.

- [X] T010 [P] Write `JobSpecTest` and `ScheduleTest` for the validation rules of the fields cited in T012 and T013 in `travako-protocol/src/test/kotlin/P/`
- [X] T011 [P] Implement `Job.kt`, `JobContext.kt`, `JobStatus.kt`, `JobFilter.kt` (cite `data-model.md JobFilter.limit`), `JobView.kt`, `TravakoListener.kt` (default no-op methods) in `travako-protocol/src/main/kotlin/P/`
- [X] T012 Implement `Schedule.kt` (sealed, four variants, `@JvmStatic` factories) enforcing `data-model.md Schedule.Cron.expression`, `data-model.md Schedule.Cron.zone`, `data-model.md Schedule.FixedRate.period`, `data-model.md Schedule.FixedRate.initialDelay`, `data-model.md Schedule.FixedDelay.delay`, `data-model.md Schedule.FixedDelay.initialDelay`, `data-model.md Schedule.Once.at`; and `TravakoException.kt` (`InvalidJobSpec`, `StoreFailure`) in `travako-protocol/src/main/kotlin/P/`
- [X] T013 Implement `JobSpec.kt` (with `Misfire`) and `JobSpecDsl.kt` (`jobSpec(...)`, reified class-handler form, `forClass`) enforcing `data-model.md JobSpec.key`, `data-model.md JobSpec.handler`, `data-model.md JobSpec.schedule`, `data-model.md JobSpec.params`, `data-model.md JobSpec.misfire`, `data-model.md JobSpec.maxAttempts`, `data-model.md JobSpec.backoff`, `data-model.md JobSpec.timeout` (tests in T010), in `travako-protocol/src/main/kotlin/P/`
- [X] T014 [P] Implement the store role interfaces `StoreClock.kt`, `RunnerStore.kt`, `JobStore.kt`, `ClaimStore.kt`, `MaintenanceStore.kt`, `TravakoStore.kt` in `travako-core/travako-core-store/src/main/kotlin/P/store/` (contracts/store-spi.md)
- [X] T015 [P] Implement the store records `JobRecord.kt`, `NewJob.kt` (`onConflict`), `UpsertResult.kt`, `ClaimRequest.kt`, `ClaimResult.kt`, `Claim.kt`, `Outcome.kt`, `NextFire.kt`, `RunnerInfo.kt`, `HeartbeatResult.kt`, `PurgeResult.kt` in `travako-core/travako-core-store/src/main/kotlin/P/store/` (data-model.md Claim, Outcome, JobRecord, RunnerInfo)
- [X] T016 Add `MutableClock.kt` (settable `java.time.Clock`) in `travako-core/travako-core-tck/src/main/kotlin/P/store/tck/`

**Checkpoint**: all three modules compile with the build rules on; tests of T010 pass.

---

## Phase 3: User Story 1 - Define and run scheduled jobs (P1) MVP

**Goal**: jobs of all four schedule kinds run at the right times with their parameters.

**Independent test**: one engine, `InMemoryStore`, `MutableClock`: each schedule kind fires at the expected instants (quickstart steps 3).

### Tests (write first)

- [X] T017 [P] [US1] `CronParserTest`, `CronNextFireTest`: table of expressions to expected instants, including a DST gap, a DST overlap, month ends and the UTC default zone (`P/engine/schedule/`, research R9)
- [X] T018 [P] [US1] `FixedRateNextFireTest`, `FixedDelayNextFireTest`, `OnceNextFireTest`, `FirstFireTest`, `NextFireCalculatorTest` (design section 8; no catch-up burst; a `Once` in the past is due immediately)
- [X] T019 [P] [US1] `InMemoryStoreContractTest` (extends `TravakoStoreContract`; runs the whole suite against `InMemoryStore`) in `travako-core/travako-core-tck/src/test/kotlin/P/store/tck/`; the contract classes themselves are written in T026
- [X] T020 [P] [US1] `JobRunnerTest`, `RunContextTest`, `OutcomeFactoryTest`, `WorkerPoolTest`, `RunningJobsTest` in `travako-engine/src/test/kotlin/P/engine/run/` (job receives params, `scheduledAt`, `attempt`, `fence`, `idempotencyKey`)
- [X] T021 [P] [US1] `HandlerRegistryTest`, `JobResolverTest` in `travako-engine/src/test/kotlin/P/engine/handler/`
- [X] T022 [US1] `PollLoopTest`, `PollWakeupTest`, `LoopSchedulerTest` plus `ManualScheduler` test helper in `travako-engine/src/test/kotlin/P/engine/loop/` (research R7); `PollLoopTest` includes a store failure: the poll backs off exponentially up to `poll.maxInterval`, fires `onStoreError`, running jobs continue, and polling resumes by itself

### Implementation

- [X] T023 [P] [US1] Cron: `CronField.kt`, `CronParser.kt`, `CronExpression.kt`, `CronNextFire.kt` in `travako-engine/src/main/kotlin/P/engine/schedule/`
- [X] T024 [P] [US1] `FixedRateNextFire.kt`, `FixedDelayNextFire.kt`, `OnceNextFire.kt`, `FirstFire.kt`, `NextFireCalculator.kt` in the same package
- [X] T025 [P] [US1] In-memory store: `InMemoryState.kt` (one lock, research R10), `InMemoryJobStore.kt`, `InMemoryClaimStore.kt`, `InMemoryRunnerStore.kt`, `InMemoryMaintenanceStore.kt`, `InMemoryStore.kt` in `travako-core/travako-core-tck/src/main/kotlin/P/store/tck/`
- [X] T026 [P] [US1] Contract classes `JobStoreContract.kt`, `ClaimStoreContract.kt`, `TravakoStoreContract.kt` (fully implemented per contracts/store-spi.md rules 1 to 5 and 10) in the same package as T025
- [X] T027 [US1] Handlers: `HandlerRegistry.kt`, `JobFactory.kt`, `JobResolver.kt` in `travako-engine/src/main/kotlin/P/engine/handler/`
- [X] T028 [US1] Run path: `RunContext.kt`, `RunningJobs.kt`, `WorkerPool.kt`, `OutcomeFactory.kt`, `JobRunner.kt` in `travako-engine/src/main/kotlin/P/engine/run/`
- [X] T029 [US1] Loops: `Loop.kt`, `LoopScheduler.kt`, `PollWakeup.kt`, `PollLoop.kt` in `travako-engine/src/main/kotlin/P/engine/loop/`
- [X] T030 [US1] Assembly: `EngineConfig.kt` (cite contracts/engine-builder.md settings table), `EngineBuilder.kt`, `TravakoEngine.kt`, `TravakoRuntime.kt`, `JobAdmin.kt`, `TravakoFacade.kt` in `travako-engine/src/main/kotlin/P/engine/`
- [X] T030a [P] [US1] `EngineConfigTest` and `EngineBuilderTest` (missing cluster or store, every range of contracts/engine-builder.md, `lease` below 3 x `heartbeat` rejected with a message naming both) in `travako-engine/src/test/kotlin/P/engine/`; write before T030
- [X] T031 [US1] Engine test `SingleNodeScheduleTest` covering quickstart step 3 and the acceptance scenarios of spec User Story 1; it also exercises `TravakoRuntime` and `TravakoFacade`

**Checkpoint**: MVP: a single node schedules and runs jobs of all four kinds; tests of T017 to T022, T031 pass.

---

## Phase 4: User Story 2 - Exactly one node runs each job (P1)

**Goal**: no duplicates and no overlap across nodes.

**Independent test**: `MultiEngineTest` three engines, 100 jobs (quickstart step 4); `ClaimRaceContract`.

- [ ] T032 [P] [US2] `ClaimRaceContract.kt`: 8 callers and several store instances against 1,000 due jobs, every job claimed once, repeated runs (contracts/store-spi.md rules 1 and 11) in `travako-core/travako-core-tck/src/main/kotlin/P/store/tck/`
- [ ] T033 [P] [US2] Handler-filter cases in `ClaimStoreContract` (exact, prefix, exclude; rule 2), `nextWakeAt` cases (rule 6), and in `JobStoreContract` a concurrent `upsertJob` of the same key from two callers gives one job and no error (spec edge case)
- [ ] T034 [US2] Make `InMemoryStore` pass T032 and T033 (fix whatever the tests find)
- [ ] T035 [US2] `PollLoop`: never queries with zero free workers, `limit = min(free, batchSize)`, adaptive sleep until `min(nextWakeAt, maxInterval)` and at least `minInterval` (design 7.1); extend `PollLoopTest` first
- [ ] T036 [US2] `MultiEngineTest` (3 engines, 100 jobs, one simulated hour: every due moment exactly once, no overlap) in `travako-engine/src/test/kotlin/P/engine/`

**Checkpoint**: SC-002 verified.

---

## Phase 5: User Story 3 - Recovery and graceful shutdown (P1)

**Goal**: a crashed node's jobs return within 40 s, a closed node's within 5 s, stale results are discarded.

**Independent test**: `MultiEngineTest` crash and close scenarios (quickstart step 5).

- [ ] T037 [P] [US3] `RunnerStoreContract.kt` (rule 7; `registerRunner` of an id that is currently UP with a recent heartbeat is rejected unless it is the same host restarting, per design section 10 removed-keys note) and `MaintenanceStoreContract.kt` (rule 8) plus the fencing cases of rule 3 in `ClaimStoreContract` in `travako-core/travako-core-tck/src/main/kotlin/P/store/tck/`; make `InMemoryStore` pass
- [ ] T038 [P] [US3] `HeartbeatLoopTest`, `HousekeepingLoopTest`, `ShutdownTest` in `travako-engine/src/test/kotlin/P/engine/loop/`
- [ ] T039 [US3] Implement `HeartbeatLoop.kt` (heartbeat then `reclaimExpired`; re-register when `runnerKnown=false`; set `isCancelled` and call `onLeaseLost` when `leasesExtended` is lower than running count) and `HousekeepingLoop.kt` (`purge`, log jobs without a live handler)
- [ ] T040 [US3] Graceful shutdown in `TravakoRuntime.kt`: stop poller, wait `shutdownTimeout`, cancel and interrupt leftovers, one `deregisterRunner`, stop threads (design 7.5); restart with the same runner id releases leftovers in `registerRunner`
- [ ] T041 [US3] Add `killedNodeIsRecoveredWithin40Seconds`, `gracefulCloseHandsBackImmediately`, `staleOwnerResultIsDiscarded`, `skewedNodeClockChangesNothing` (one engine's `Clock` set 10 minutes off; due times and leases still come from `StoreClock`, FR-007), `duplicateRunnerIdIsRejected` to `MultiEngineTest`

**Checkpoint**: SC-003 verified.

---

## Phase 6: User Story 4 - Runtime registration (P2)

**Goal**: add, change, remove jobs and handlers while running.

**Independent test**: `RuntimeRegistrationTest` (quickstart step 6).

- [ ] T042 [P] [US4] `ClassHandlersTest` (allow-list, assignable to `Job` only, no-arg constructor), `MissingHandlerCacheTest`, `JobAdminTest` in `travako-engine/src/test/kotlin/P/engine/`
- [ ] T043 [P] [US4] `RuntimeRegistrationTest`: schedule on A runs on A or B within the poll interval; `scheduleIfAbsent` leaves an existing job untouched; `reschedule`, `updateParams`, `pause`, `resume`, `triggerNow`, `cancel` (also while running); `registerHandler` and `unregisterHandler`; class handler released by a node that cannot resolve it and run by the other
- [ ] T044 [US4] Implement `ClassHandlers.kt`, `MissingHandlerCache.kt` in `travako-engine/src/main/kotlin/P/engine/handler/`; extend `JobResolver.kt` for `class:` names
- [ ] T045 [US4] Complete `JobAdmin.kt` and `TravakoFacade.kt` for every method of contracts/protocol-api.md `Travako`; local `schedule`, `triggerNow`, `resume` call `PollWakeup`; declared-job sync modes `DECLARED_WINS`, `CREATE_ONLY`, `OFF` at `start()`
- [ ] T046 [US4] Released-claim path in `JobRunner.kt`: unresolvable class handler gives `Outcome.Released`, local exclude for `classHandlers.negativeCache`, `onHandlerMissing`

**Checkpoint**: SC-004 verified.

---

## Phase 7: User Story 5 - Retries, misfire, timeout (P2)

**Goal**: predictable failure and lateness handling.

**Independent test**: quickstart step 7.

- [ ] T047 [P] [US5] `BackoffTest`, `MisfireCheckTest`, `RetryTest`, `TimeoutTest` in `travako-engine/src/test/kotlin/P/engine/run/` (retry delay `backoff * attempt`; final failure: recurring to next fire, `Once` to `FAILED`; `Skip` and `FireNow` per design section 8)
- [ ] T048 [US5] Implement `Backoff.kt`, `MisfireCheck.kt`; extend `OutcomeFactory.kt` and `JobRunner.kt` for retry, final failure, misfire and timeout (interrupt, `isCancelled`, count as failure), citing `data-model.md JobSpec.maxAttempts`, `JobSpec.backoff`, `JobSpec.timeout`, `JobSpec.misfire`

**Checkpoint**: acceptance scenarios of User Story 5 pass.

---

## Phase 8: User Story 6 - Pluggable store (P2)

**Goal**: a third party can verify a store with one test class.

**Independent test**: quickstart step 2.

- [ ] T049 [US6] `FaultyClaimStore` test double (claim can be won twice) and `ContractSuiteDetectsFaultTest` asserting `ClaimRaceContract` fails against it (SC-006) in `travako-core/travako-core-tck/src/test/kotlin/P/store/tck/`
- [ ] T050 [US6] `CompositeStoreTest`: assemble a `TravakoStore` from per-role classes with Kotlin delegation and run the engine on it (spec User Story 6, scenario 3)
- [ ] T051 [US6] Write the "custom store" usage in the module README `travako-core/travako-core-tck/README.md` (copy of contracts/store-spi.md usage; one dependency and one test class)

---

## Phase 9: User Story 7 - Observability (P3)

**Goal**: events reach listeners; a failing listener cannot affect scheduling.

- [ ] T052 [P] [US7] `ListenerTest`, `ListenerDispatcherTest`, `IdleLoadTest` (counting store wrapper that counts per operation: poll, heartbeat, reclaim, about 24 per minute expected, at most 25 allowed, SC-005) in `travako-engine/src/test/kotlin/P/engine/`
- [ ] T053 [US7] Fire `onClaimed`, `onStarted`, `onSucceeded`, `onFailed`, `onSkipped`, `onLeaseLost`, `onHandlerMissing`, `onStoreError` from the engine through one safe dispatcher class `ListenerDispatcher.kt` in `travako-engine/src/main/kotlin/P/engine/` (catches and logs listener exceptions)

---

## Phase 10: User Story 8 - Code rules enforced (P3)

**Goal**: already built in Phase 1; this phase proves it stays true as the code grew.

- [ ] T054 [US8] Run quickstart step 1 again on the finished code base; fix every detekt, Enforcer or ArchUnit finding by restructuring (never by raising limits); any suppression carries an inline reason
- [ ] T055 [US8] Add a `ClassInventoryTest` in `travako-engine/src/test/kotlin/P/engine/` asserting the packages and public classes match plan.md Source Code (catches drift)

---

## Phase 11: Polish and cross-cutting

- [ ] T056 [P] `JavaSmokeTest` in `travako-engine/src/test/java/P/engine/` (research R12; quickstart step 9) and a minimal example of under 15 lines in `travako-engine/README.md` (SC-001)
- [ ] T057 [P] Run quickstart steps 1 to 9 end to end and record the results in `specs/001-scheduler-engine/quickstart.md` under a "Last validated" line
- [ ] T058 [P] Update `README.md` module list and `docs/design/v4-design.md` with decisions that changed during implementation (detekt/Enforcer split, `JobFilter` fields, `retainDone`/`retainRunners` names)
- [ ] T059 Run `graphify update .` after the last code change (project rule in `CLAUDE.md`); remove the Sync Impact Report comment from `.specify/memory/constitution.md` before the first commit

---

## Dependencies and order

- Phase 1 (T001 to T009) first; T003 and T004 are spikes that can change later tasks.
- Phase 2 (T010 to T016) blocks every story.
- US1 (Phase 3) blocks the others (store, engine skeleton). After it: US2, US3, US4, US5 are mostly independent; US3 builds on the loops of US1 and US2's `PollLoop` rules; US4 and US5 both edit `JobRunner.kt`, so do US5 after US4 or coordinate (T046, T048).
- US6 depends on the contract classes of US1 to US3. US7 depends on the engine of US1. US8 (T054, T055) runs last.
- Within a story: tests, then records or interfaces, then implementation.

## Parallel examples

- Phase 2: T010, T011, T014, T015 touch different modules or files.
- US1 tests T017 to T021 are all `[P]`; T023, T024, T025, T026 are all `[P]`.
- After US1: US4 tests (T042, T043), US5 tests (T047), US7 tests (T052) can be written in parallel.

## Implementation strategy

1. **MVP**: Phases 1 to 3 (single node runs all schedule kinds, rules enforced).
2. **Cluster correctness**: Phases 4 and 5 (no duplicates, recovery): the release gate for spec 001.
3. **Feature complete**: Phases 6 to 9, then Phases 10 and 11.
4. Stop after each checkpoint and run `mvn -q verify`.

## Counts

60 tasks: Setup 9, Foundational 7, US1 16, US2 5, US3 5, US4 5, US5 2, US6 3, US7 2, US8 2, Polish 4.
