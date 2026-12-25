# Tasks: Database Store and Contract Suite

**Input**: Design documents in `specs/002-database-store-and-contract-suite/` (plan.md, spec.md, research.md, data-model.md, contracts/exposed-store.md, quickstart.md)

**Prerequisites**: plan.md, spec.md. Constitution: `.specify/memory/constitution.md` 1.0.1.

**Tests**: INCLUDED, written first. Constitution Principle V: a same-named test class per class with behaviour; the
store passes the shared contract suite of `travako-core-tck`.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel; **[Story]**: US1 to US4 from spec.md; none for Setup, Foundational and Polish
- Field constraints are cited as `data-model.md Entity.field` and are not restated.
- Paths: `P` = `io/arkitik/travako/store/exposed`; module dir `travako-core/travako-core-exposed/`; sources in
  `src/main/kotlin/P`, tests in `src/test/kotlin/P`.

---

## Phase 1: Module and tooling

- [x] T001 Create `travako-core/travako-core-exposed/pom.xml` (parent `travako-core`, depends on `travako-core-store`, Exposed core/jdbc/java-time and `slf4j-api`; test scope: `travako-core-tck`, junit-jupiter, H2, `slf4j-simple`), add it to `travako-core/pom.xml` modules, manage the Exposed, driver and Testcontainers versions in the root `pom.xml`, and give it the same kotlin, detekt (antrun) and `-Xexplicit-api=strict` wiring as `travako-core-store`
- [x] T002 [P] Enforcer: ban `org.springframework`, `io.arkitik.radix` and `io.arkitik.travako:travako-engine` in the new module POM; add `org.jetbrains.exposed` and `java.sql` driver bans to the `travako-engine` POM (design 4.6); add the Exposed packages to the ArchUnit rule of `travako-engine` `PackageRulesTest`
- [x] T003 [P] `PackageRulesTest.kt` in the new module (no Spring, no engine, no package cycle) and a smoke test `ExposedSmokeTest.kt` that opens H2 in memory through Exposed and runs `SELECT 1`

## Phase 2: Foundational (blocks every story)

**Purpose**: tables, mapping, clock, configuration and transaction helper that every role uses.

- [x] T004 [P] `ExposedStoreConfigTest.kt` then `ExposedStoreConfig.kt` (config, `SchemaMode`, `ClaimStrategy`) with prefix validation (research R8; data-model.md rules)
- [x] T005 [P] `ParamsJsonTest.kt` then `ParamsJson.kt`: flat string map to and from JSON text, escaping, 64 KB limit (data-model.md `JobRecord.params`)
- [x] T006 [P] `ScheduleColumnsTest.kt` then `ScheduleColumns.kt`: `Schedule` to and from the four schedule columns for CRON, FIXED_RATE, FIXED_DELAY, ONCE (data-model.md `travako_job.schedule_*`)
- [x] T007 `TablesTest.kt` then `Tables.kt`: `JobTable` and `RunnerTable` with prefix, column types and indexes (data-model.md `travako_job`, `travako_runner`)
- [x] T008 `JobRowMapperTest.kt` then `JobRowMapper.kt`: row to `JobRecord` and `JobRecord` to row values; a damaged schedule or params value raises `StoreFailure` naming the job (research R7)
- [x] T009 [P] `DbClockTest.kt` then `DbClock.kt`: database time with one-second monotonic cache, an `internal` source for the contract's `MutableClock` (research R3)
- [x] T010 [P] `TransactionsTest.kt` then `Transactions.kt`: one short transaction per call, mapping SQL exceptions to `StoreFailure`

## Phase 3: User Story 1 and 2 (P1), roles on H2 against the shared contract suite

**Goal**: the database store passes `TravakoStoreContract` (rules 1 to 13) on H2. **Independent test**: `ExposedStoreContractTest` green with the same test count as `InMemoryStoreContractTest`.

- [x] T011 [US2] `ExposedStoreContractTest.kt` (extends `TravakoStoreContract`; `newStore(clock)` builds an empty H2 schema in `CREATE` mode; `callerStores` returns several `ExposedStore` over one `DataSource`); it fails until T012 to T019
- [x] T012 [US1] `ExposedStoreTest.kt` then `ExposedStore.kt`: assembly by Kotlin `by` delegation of the four roles and `DbClock`, `@JvmOverloads` constructors (contracts/exposed-store.md)
- [x] T013 [P] [US1] `ExposedJobStoreTest.kt` then `ExposedJobStore.kt`: `upsertJob` (OnConflict UPDATE, KEEP, UPDATE_SPEC no-op on unknown key, concurrent insert falls back to update), `find`, `list`, `deleteJob`, `setPaused`, `triggerNow`
- [x] T014 [P] [US1] `ExposedRunnerStoreTest.kt` then `ExposedRunnerStore.kt`: `registerRunner` (duplicate id by another live host, releases old jobs), `heartbeat`, `deregisterRunner` (data-model.md `travako_runner`)
- [x] T015 [P] [US1] `ExposedMaintenanceStoreTest.kt` then `ExposedMaintenanceStore.kt`: `reclaimExpired` (+1 version), `purge`
- [x] T016 [US1] `ClaimQueryTest.kt` then `ClaimQuery.kt`: candidate select with handler filter, exclusions, `limit + 1` and `nextWakeAt`
- [x] T017 [US1] `ExposedClaimStoreTest.kt` then `ExposedClaimStore.kt` `claimDue`: per-candidate conditional update, won rows read back, retry `scheduledAt = lastFireAt` (store-spi rule 13)
- [x] T018 [US1] `CompletionUpdateTest.kt` then `CompletionUpdate.kt`: the new row state per `Outcome` (retry attempt, pause request, lastFireAt, DONE/FAILED), error trimmed to the column size (data-model.md `JobRecord.last_error`)
- [x] T019 [US1] `ExposedClaimStore.complete`: fenced conditional update using `CompletionUpdate`; stale claim returns `false`
- [x] T020 [US2] Wire `ClaimRaceContract` repeat count to `-Dtravako.race.rounds` if needed and make `ContractSuiteDetectsFaultTest` unaffected; run `mvn -pl travako-core/travako-core-exposed -am verify` until the H2 contract run is green

## Phase 4: User Story 3 (P2), schema modes and prefix

**Goal**: operator controls the schema. **Independent test**: start against an empty database in each mode.

- [x] T021 [US3] `SchemaCheckTest.kt` then `SchemaCheck.kt`: `NONE` does nothing, `VALIDATE` lists each missing table or column by name (SC-005), `CREATE` creates tables and indexes
- [x] T022 [US1] `PrefixTest.kt`: with prefix `app_` only `app_travako_job` and `app_travako_runner` exist and are used; an invalid prefix is rejected at startup with a clear message

## Phase 5: User Stories 1, 2 and 4, real databases and skip-locked

**Goal**: SC-001 on PostgreSQL, MySQL and Oracle; opt-in `SKIP_LOCKED`.

- [x] T023 [US1] Test base `ContainerDatabase` (Testcontainers, skipped with a message when Docker is unavailable) and `ExposedPostgresContractTest` (`postgres:16-alpine`); fix dialect issues in the store without database-specific branches where possible
- [x] T024 [P] [US1] `ExposedMysqlContractTest` (`mysql:8.4`)
- [x] T025 [P] [US1] `ExposedOracleContractTest` (`gvenzl/oracle-free:slim-faststart`, Oracle JDBC driver in test scope)
- [x] T026 [US4] `SkipLockedClaimTest.kt` (contract suite and race with `SKIP_LOCKED` on PostgreSQL, MySQL, Oracle) then the `SKIP_LOCKED` path in `ClaimQuery`/`ExposedClaimStore`; startup failure with a clear message on H2 (contracts/exposed-store.md)

## Phase 6: Scenarios, limits, docs, polish

- [x] T027 [US1] `ClockSkewTest.kt`: a JVM clock set 10 minutes off changes no due time or expiry (SC-004); times survive a JVM default zone with daylight saving
- [x] T028 [US1] `ThreeNodeTest.kt`: three engines over one database run jobs once each (needs a test-scope dependency on `travako-engine`; the production module does not depend on it)
- [x] T029 [P] [US2] Race repeats: run `ClaimRaceContract` for 100 rounds on H2 and PostgreSQL (`-Dtravako.race.rounds=100`), SC-002
- [x] T030 [P] [US1] `DamagedRowTest.kt`: a damaged schedule or params row is reported for that job and skipped by `list` and `claimDue`; params over 64 KB rejected; long error text trimmed
- [x] T031 [P] Docs: update `travako-core-tck/README.md` (third-party use, SC-006), `docs/design/v4-design.md` (class table), `specs/001-scheduler-engine/contracts/store-spi.md` if any rule was clarified, root README note
- [x] T032 Run `mvn clean verify` three or more times, `graphify update .`, tick `quickstart.md` scenarios, keep `ClassInventoryTest`/plan consistent

## Dependencies and order

Phase 1 then 2 (blocking). Phase 3: T011 first (red), then T012 to T019 (T013 to T015 parallel), T020 last. Phases 4 and 5 need
phase 3. T024, T025 parallel to T023 once its base exists. Phase 6 after phase 5.

## MVP

Phases 1 to 3: the database store on H2 passes the full contract suite.

## Phase 7: QC fixes (after Travako-QC)

- [x] T033 Read the database clock as an epoch number per dialect (`DatabaseTime.kt`), test `DbClock` for real on every database in five JVM zones (`ClockScenarios.kt`)
- [x] T034 Make the portable claim reject a stale read: version bump on writes that change fire time or status, fire time and handler in the claim WHERE (`PortableWinner.kt`, `JobUpserts.kt`, `JobPauses.kt`, `ExposedJobStore.kt`); test `RaceWindowScenarios.kt`
- [x] T035 Keep a pause request landing during `complete` (`ExposedClaimStore.kt`); audit of the other read-then-write paths in the QC report
- [x] T036 Share prefix, schema, damaged-row, size-limit, three-node, race-window and connection-loss scenarios across H2, PostgreSQL, MySQL and Oracle (`*Scenarios.kt`, `TestTarget.kt`, `HookedDataSource.kt`)
- [x] T037 Explicit no-Docker policy and `fast` and `nightly` profiles (`TestTarget.kt` `Containers`, module `pom.xml`)
- [x] T038 Quarantine damaged rows (`DamagedRows.kt`), runner registration race (`ExposedRunnerStore.kt`), schema check messages (`SchemaCheck.kt`), skip-locked version probe (`SkipLockedWinner.kt`), race rounds at least 1 (`ClaimRaceContract.kt`)
- [x] T039 Docs: quickstart, research R5, design 6.4, data-model notes, contracts versions

## Phase 8: QC round 2

- [x] T040 Return won jobs when the read back fails (`ExposedClaimStore.kt` `fresh`); test in `ConnectionLossScenarios.kt`
- [x] T041 Apply the quarantine to the next wake query, retry damaged reads up to 10 times, run RaceWindow, DamagedRow and ConnectionLoss scenarios also with `SKIP_LOCKED` (`ClaimQuery.kt`, `SkipLockedWinner.kt`, `ScenarioBase.kt`)
- [x] T042 Deterministic runner registration test with a hook between read and write (`RunnerRegistrationScenarios.kt`)
- [x] T043 Quickstart patterns exact; `-am` note

## Phase 9: code review fixes

- [x] T044 Clock: SQL Server query, unknown database refused at start, MySQL zone-independent query, `DbClock` midpoint anchor and monotonic (`DatabaseTime.kt`, `DbClock.kt`, `StoreParts.kt`)
- [x] T045 Lost commit reply: Exposed retry off, the store never retries, claim re-reads its own rows after a failed update (`Transactions.kt`, `PortableWinner.kt`, `SkipLockedWinner.kt`)
- [x] T046 Params limit in UTF-8 bytes (`ParamsJson.kt`); upsert repairs unreadable rows and returns milliseconds (`JobRepairs.kt`, `JobUpserts.kt`); shared quarantine in the claim store; schema check states (`SchemaCheck.kt`)
- [x] T047 Tests: `UpsertScenarios`, `DatabaseTimeTest`, `SchemaStateTest`, `MysqlDstClockTest`, lost commit in `ConnectionLossScenarios`, multi-byte in `DamagedRowScenarios`, `DbClockTest`

## Phase 10: code review fixes, round 2

- [x] T048 `JobRepairs.kt` guarded by status (RUNNING and PAUSED keep state, owner, lease, version); `RepairStateScenarios`
- [x] T049 No retry anywhere: `Transactions.kt` runs once (class 40 replay removed), `defaultMaxAttempts = 1`; `NoRetryScenarios` (40001, 40003, 08006, MySQL 1205, Oracle 61000 and 72000 on every call)
- [x] T050 Recovery adopts only this call's rows: `PortableWinner.kt` (turns, no re-read after an empty update), `SkipLockedWinner.kt` (selected keys and versions); `SameRunnerClaimScenarios`
- [x] T051 Discriminating tests: unknown database at `StoreParts` start (`DatabaseTimeTest`), missing grant (`SchemaScenarios`, PostgreSQL and MySQL)
- [x] T052 MySQL clock text in design 6.4 and research R10 matches the code
- [x] T054 Concurrent schema creation (spec 003 round 3, owner decision 5): `SchemaLock.kt`, `SchemaLockDialects.kt`, `SchemaCheck.kt` (create under the lock, then validate), KDoc of `SchemaMode.CREATE`; `ConcurrentCreateScenarios` on H2, PostgreSQL, MySQL, Oracle (four starts at once, a start waits for a held lock, a lock timeout)
- [x] T055 Round 4: Oracle container init grants `DBMS_LOCK` (`ExposedOracleContractTest.kt`, `SharedDatabase.afterStart`) and creates user `nolock`; WARN in the Oracle fallback (`SchemaLockDialects.unlockedMessage`) with `OracleFallbackScenarios`; `withRelease` keeps the original failure (`SchemaLockTest`); Oracle lock by name (`ALLOCATE_UNIQUE`), PostgreSQL 64-bit key
- [x] T053 `registerRunner` in separate transactions (update, check, insert), so that no retry is needed against a MySQL deadlock (`ExposedRunnerStore.kt`)
