# Quickstart: validating the v3 migration

**Nothing below was run by the author of this plan; Travako-QC runs it.** Paths are relative to the repository root.

## Prerequisites

JDK 21, Maven, Docker (for the PostgreSQL, MySQL and Oracle tests; H2 needs none).

## 1. Unit and H2 tests

`mvn -pl travako-liquibase -am verify` runs the converter tests, the changelog tests on H2 against the seeded v3 fixtures
(`src/test/resources/v3/`), the re-run test and the no-zone test. Expected: all green; no v3 table is changed by the default changelog (research R5).

## 2. The same fixtures on the other databases

`mvn -pl travako-liquibase verify` (Docker needed; `-Pfast` runs H2 and PostgreSQL only, `-Dtravako.containers=skip` none). Expected: the 20-job set migrates at 100% on
PostgreSQL, MySQL and Oracle (SC-001).

## 3. Refusal without a zone

Covered by `NoZoneTest`: the run halts naming `travako.zone`; a second query shows no v4 table and unchanged v3 tables
(SC-006).

## 4. Re-run

Covered by `RerunTest`: dump `travako_job` after run one and after a forced second run; the dumps are equal (SC-002).

## 5. Load with the v4 engine

`EngineLoadsMigratedJobsTest` (test scope only) opens the migrated H2 database with `ExposedStore` and the engine and
asserts that schedules, handlers and params survive. Expected: green.

## 6. Scale

`mvn -pl travako-liquibase verify -Pslow` migrates 100,000 jobs; write the printed time into the guide (SC-003).

## 7. Manual: the guide

Port `samples/travako-sample-spring`'s v3 predecessor (git history) using only `docs/upgrade-v3-to-v4.md` (SC-004).
