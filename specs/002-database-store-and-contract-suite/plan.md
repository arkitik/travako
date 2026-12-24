# Implementation Plan: Database Store and Contract Suite

**Branch**: `002-database-store-and-contract-suite` | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)

## Summary

Ship `travako-core-exposed`, the default store: it keeps jobs and runners in two relational tables through Exposed and
implements every store role of spec 001 with portable conditional writes (no vendor locking by default, an optional
`skip-locked` claim strategy). The contract suite and its in-memory reference already exist from spec 001
(`travako-core-tck`); this feature proves the database store against that same suite on H2, PostgreSQL, MySQL and Oracle
(Testcontainers), adds the database-specific tests (clock skew, prefix, schema modes, damaged rows, size limits) and
makes the suite easy to consume from another module. The technical source is `docs/design/v4-design.md`, sections 6.4,
9 and 10; decisions are in [research.md](./research.md).

## Technical Context

**Language/Version**: Kotlin 2.3.20, JVM 21 (as spec 001).

**Primary Dependencies**: `travako-core-exposed`: `travako-core-store`, `org.jetbrains.exposed` core, jdbc and java-time
(1.6.2, already in the local repository), kotlin-stdlib, `slf4j-api`. No Spring, no engine, no JDBC driver at compile or
runtime scope (the application brings the driver). Test scope: `travako-core-tck`, JUnit 5, H2, the PostgreSQL, MySQL and
Oracle drivers, Testcontainers 2.0.5 (junit-jupiter, postgresql, mysql, oracle-free), `slf4j-simple`.

**Storage**: Relational database. Two tables, `travako_job` and `travako_runner` (design 9.1, 9.2), with an optional
prefix. Supported: H2, PostgreSQL, MySQL, Oracle (tested); MariaDB, SQL Server (expected to work, untested).

**Testing**: The shared `TravakoStoreContract` (all role contracts, rules 1 to 13) per database, `ClaimRaceContract` over
several store instances on one database, plus store-specific tests per class. Real databases through Testcontainers;
tests of a container database fail when Docker is unavailable unless `-Dtravako.containers=skip` (or `-Pfast`) is given, and then say loudly that they were skipped (the H2 run never needs Docker).

**Target Platform**: JVM 21 library.

**Project Type**: Library; Maven module `travako-core/travako-core-exposed` (the module list of the constitution already
names it).

**Performance Goals**: Race test of 8 callers and 1,000 due jobs claims every job exactly once, repeated runs (SC-002).
`now()` costs at most one query per second.

**Constraints**: constitution limits (150-line classes, 20-line functions, at most 4 parameters, complexity 8, at most
10 functions per class), `explicitApi()` strict, `internal` by default, the engine never imports Exposed or JDBC, no
transaction spans a job run, all times come from the database clock.

**Scale/Scope**: About 14 production classes; five table-driven test classes per database.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.* Checked against constitution 1.0.1.

| Principle / rule                                  | Status | How the plan complies                                                                                                                                  |
|---------------------------------------------------|--------|--------------------------------------------------------------------------------------------------------------------------------------------------------|
| I. Single responsibility, small units             | Pass   | One role per class, mapping and SQL building in small classes (inventory below); detekt enforces the limits.                                           |
| II. Two layers, few interfaces, `internal` default | Pass   | No new interface (the roles exist already); public API is `ExposedStore`, `ExposedStoreConfig` and its two enums only; no `Impl`/`Manager`/`Util` names. |
| III. Framework-free core                          | Pass   | Exposed lives only in this module; the Enforcer ban on an engine dependency on a store implementation is added now (design 4.6).                       |
| IV. Correct under failure by construction         | Pass   | Claim and complete are single conditional updates fenced by `version`; every call is its own short transaction; time comes from `DbClock` (R3, R4).    |
| V. Test-first, contract-verified                  | Pass   | The store passes `TravakoStoreContract` and `ClaimRaceContract` on every database; each class has a same-named test; tests are written first (tasks).   |
| Technology and structure constraints              | Pass   | Package `io.arkitik.travako.store.exposed`, flat; module already listed; the constitution needs no amendment.                                          |

**Gate result**: Passed. **Re-check after design (Phase 1)**: Pass; the design adds no layer and no public type beyond
the three named in [contracts/exposed-store.md](./contracts/exposed-store.md).

## Project Structure

### Documentation (this feature)

```text
specs/002-database-store-and-contract-suite/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md  tasks.md
├── contracts/exposed-store.md       # public API, configuration, schema modes, error behaviour
└── checklists/requirements.md
```

### Source Code (repository root)

```text
travako-core/travako-core-exposed/            # io.arkitik.travako.store.exposed (depends on travako-core-store)
├── pom.xml                                   # Exposed, slf4j-api; Enforcer: no Spring, radix; tck and drivers test scope
└── src/
    ├── main/kotlin/io/arkitik/travako/store/exposed/
    │   ├── ExposedStore.kt  ExposedStoreConfig.kt          # public: assembly (delegation) and configuration
    │   ├── ExposedJobStore.kt  ExposedClaimStore.kt  ExposedRunnerStore.kt  ExposedMaintenanceStore.kt
    │   ├── DbClock.kt  DatabaseTime.kt  Tables.kt  JobRowMapper.kt  ScheduleColumns.kt  ParamsJson.kt
    │   ├── CompletionUpdate.kt  ClaimQuery.kt  ClaimWinner.kt  PortableWinner.kt  SkipLockedWinner.kt
    │   ├── JobUpserts.kt  JobRepairs.kt  JobPauses.kt  JobReleases.kt  DamagedRows.kt  SchemaCheck.kt  StoreParts.kt  Transactions.kt
    └── test/kotlin/io/arkitik/travako/store/exposed/
        ├── ExposedStoreContractTest.kt (H2) + one subclass per container database
        ├── DbClockTest.kt  JobRowMapperTest.kt  ScheduleColumnsTest.kt  ParamsJsonTest.kt  CompletionUpdateTest.kt
        ├── ClaimQueryTest.kt  SchemaCheckTest.kt  ExposedStoreConfigTest.kt  PackageRulesTest.kt
        ├── SharedDatabase.kt  ContainerStoreContractTest.kt  Exposed{Postgres,Mysql,Oracle}[SkipLocked]ContractTest.kt
        ├── TestTarget.kt  HookedDataSource.kt  ScenarioBase.kt  TimeZoneRoundTrip.kt  SkipLockedSupportTest.kt  DamagedRowsTest.kt
        └── {Prefix,Schema,DamagedRow,Upsert,Clock,ThreeNode,RaceWindow,RunnerRegistration,ConnectionLoss}Scenarios.kt  DatabaseTimeTest  SchemaStateTest  MysqlDstClockTest  RepairStateScenarios  NoRetryScenarios  SameRunnerClaimScenarios   # one body, four databases
        └── ClockSkewTest.kt  PrefixTest.kt  ThreeNodeTest.kt   # database-specific scenarios (spec US1, US3)
```

**Structure Decision**: One new Maven module, as the constitution lists. The aggregator `travako-core/pom.xml` gets the
module; the root POM manages the Exposed, driver and Testcontainers versions. `travako-core-tck` gets README text for
third-party use (SC-006); its code needs no change unless a contract proves database-hostile.

## Delivery order

1. **Module and tooling**: POM, Enforcer, detekt, ArchUnit, the engine-does-not-depend-on-a-store ban, H2 smoke test.
2. **Tables, mapping, clock, config**: `Tables`, `JobRowMapper`, `ScheduleColumns`, `ParamsJson`, `DbClock`,
   `ExposedStoreConfig`, `Transactions`, with unit tests first.
3. **Roles**: job, runner, maintenance, then claim and complete (`ClaimQuery`, `CompletionUpdate`), each driven by the
   contract on H2.
4. **Schema modes and prefix**: `SchemaCheck` (none, validate, create), prefix validation.
5. **Real databases**: PostgreSQL, MySQL, Oracle containers; fix dialect problems without database-specific branches
   where possible; skip-locked strategy.
6. **Scenarios**: clock skew, three-node engine run, race repeats, damaged rows, size limits; docs, README, graph update.

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|--------------------------------------|
| none      |            |                                      |
