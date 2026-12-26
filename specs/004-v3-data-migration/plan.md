# Implementation Plan: v3 Data Migration

**Branch**: `003-spring-boot-starter` (unchanged by the brief; no branch is created) | **Date**: 2026-12-25 |
**Spec**: [spec.md](./spec.md)

## Summary

Extend the existing `travako-liquibase` module so that one Liquibase run (a) creates the v4 tables and indexes on any
supported database (new installs, US3), (b) copies every v3 job and its params into them, with the schedule, state and
due time converted as design section 15.3 says (US1), (c) refuses to start without the operator's zone and never loses
or duplicates a job when re-run (US2), and (d) prints a report (US5). The upgrade guide (US4) is `docs/upgrade-v3-to-v4.md`.
Technical source: `docs/design/v4-design.md` sections 9, 15 and 16 phase 4; decisions in [research.md](./research.md).
**Planning only: nothing here was built or run.**

## Technical Context

**Language/Version**: Kotlin 2.3.20, JVM 21 (as specs 001 to 003); changelogs in Liquibase XML.

**Primary Dependencies**: `liquibase-core` in **provided** scope (a `customChange` and a custom precondition implement
Liquibase interfaces; consumers already have Liquibase). No dependency on `travako-engine`, `travako-core-*` or any
application framework (FR-012); Enforcer bans enforce it. Test scope: JUnit 5, H2, `liquibase-core`, Testcontainers
(PostgreSQL, MySQL, Oracle, as spec 002), ArchUnit.

**Storage**: the user's database. v3 tables are read; v4 tables `travako_job` and `travako_runner` are written, with the
same optional prefix (`travako.table-prefix`) on both sides.

**Testing**: a seeded v3 schema fixture (the v3 DDL created by `V3Schema` in the type of each database, from the v3 table
definitions, R2) run through the real changelog on H2 first, then on the three container databases; a 20-job
representative set (SC-001), a re-run test (SC-002), a 100,000-job timing test (SC-003, tagged, off by default), a
no-zone test (SC-006), and a load of the result with the v4 engine **in the test module only** (design 15, last
paragraph), which proves schedules and params survive.

**Target Platform**: any Liquibase 4.x run (Maven plugin, CLI, Spring Boot's Liquibase) on H2, PostgreSQL, MySQL, Oracle.

**Project Type**: Library (jar of changelogs plus one small Java/Kotlin package) and documentation.

**Performance Goals**: 100,000 jobs without error; the time is measured once and written in the guide (SC-003).

**Constraints**: constitution limits (150-line classes, 20-line functions, at most 4 parameters, complexity 8, at most
10 functions per class), explicit API mode, `internal` by default; the only public classes are the two that Liquibase
must instantiate by name (R7).

**Scale/Scope**: about 9 production classes in `io.arkitik.travako.liquibase`, 3 new changelog files, one guide.

## Constitution Check

*GATE: before Phase 0. Re-checked after Phase 1.* Constitution 1.0.1.

| Principle / rule                                   | Status | How the plan complies |
|----------------------------------------------------|--------|-----------------------|
| I. Single responsibility, small units              | Pass   | One class per job: zone and layout check, v3 reader, row converter, schedule converter, param folder, writer, batch loop, report; limits enforced by detekt. |
| II. Two layers, few interfaces, `internal` default | Pass   | No new interface of its own. Two public classes only because Liquibase loads them by name (`MigrateV3Jobs`, `ZoneAndLayoutCheck`); all else `internal`. |
| III. Framework-free core                           | Pass   | Nothing in engine, protocol or store changes. The migration imports none of them (Enforcer + ArchUnit, FR-012); the engine is used only in a test that loads the result. |
| IV. Correct under failure by construction          | Pass   | Insert-if-absent per (cluster, key), commit per batch, deterministic ids: a failure at any point leaves a state that a re-run completes without duplicates (FR-007, R4). |
| V. Test-first, contract-verified                   | Pass   | Tests precede code in every phase; a same-named test class per class; the result is read back through the v4 store contract in the end-to-end test. |
| Technology and structure constraints               | Pass   | Module `travako-liquibase` is in design 4.1; no new module, no amendment, no new artifact. `provided` Liquibase is not a runtime dependency ("none at runtime" holds). |

**Gate result**: Passed. Owner decision D5 (changed in round 2: read the released v3 layout, research R2 and R5) is applied; R1, R6 and R9 are defaults the owner may change. **Re-check after design**: Pass.

## Project Structure

```text
specs/004-v3-data-migration/   spec.md plan.md research.md data-model.md quickstart.md tasks.md contracts/
docs/upgrade-v3-to-v4.md       the guide (US4); linked from README.md
travako-liquibase/
  pom.xml                      liquibase-core (provided), test dependencies, Enforcer bans
  src/main/resources/db/changelog/travako/
    travako-changelog-master.xml            properties and the four includes below (no server-key step)
    v4.0.0/replace-server-with-server-key.xml   unchanged and not referenced (owner decision D5, changed in round 2:
                                            the migration reads the released v3 layout and alters no v3 table)
    v4.0.0/00-preconditions.xml             zone + layout check (HALT before any change)
    v4.0.0/10-create-v4-tables.xml          travako_job, travako_runner, indexes (prefix aware)
    v4.0.0/20-migrate-v3-jobs.xml           one customChange, runInTransaction=false
    v4.0.0/90-drop-v3.xml                   only with parameter travako.drop-v3=true (research R6)
  src/main/kotlin/io/arkitik/travako/liquibase/
    MigrateV3Jobs, ZoneAndLayoutCheck      (public: Liquibase loads them by name)
    MigrationSettings, MigrationRun, V3JobReader, V4JobWriter, JobConverter, ScheduleConverter, ParamFolder,
    MigrationReport, ReportPublisher, Jobs (V3Job, V4Job), SkipJob (internal)
  src/test/kotlin/...            same-named tests; V3Schema creates the v3 tables per database; v3/public-surface.txt
```

The module has no Kotlin sources today (resources only); the Kotlin plugin and compiler setup are copied from
`travako-core-store` (task T001).
