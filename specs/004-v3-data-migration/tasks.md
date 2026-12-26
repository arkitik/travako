# Tasks: v3 Data Migration

**Input**: `specs/004-v3-data-migration/` (plan.md, spec.md, research.md, data-model.md, contracts/, quickstart.md)

**Prerequisites**: plan.md, spec.md. Constitution: `.specify/memory/constitution.md` 1.0.1.

**Tests**: INCLUDED, written first. A same-named test class per class with behaviour. Nothing was run by the author
(checkboxes mean "written"); Travako-QC runs the build. **No task is blocked**; R1, R6, R9 are defaults the owner may change; owner decision D5 (research R5) is applied.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel; **[Story]**: US1 to US5; none for Setup, Foundational and Polish
- Field constraints are cited as `data-model.md V4Job.<column>` and not restated.
- Paths: `P` = `io/arkitik/travako/liquibase`; module dir `travako-liquibase/`; sources in `src/main/kotlin/P`, tests in
  `src/test/kotlin/P`, v3 fixtures in `src/test/resources/v3/`.

---

## Phase 1: Module and tooling

- [x] T001 `travako-liquibase/pom.xml`: Kotlin plugin as `travako-core-store`; `liquibase-core` provided; test: JUnit 5, H2, Testcontainers (PostgreSQL, MySQL, Oracle), ArchUnit, `slf4j-simple`, `travako-core-store-exposed` and `travako-engine` in **test** scope only; root `pom.xml` adds a `liquibase.version` property (research R1)
- [x] T002 [P] Enforcer in that POM: ban `travako-engine`, `travako-core-*` and any `org.springframework*` at compile scope (FR-012)
- [x] T003 [P] `PackageRulesTest.kt`: no main class imports the engine, store, Exposed or Spring; only `MigrateV3Jobs` and `ZoneAndLayoutCheck` are public (FR-012, research R7)
- [x] T004 [P] v3 fixtures `src/test/resources/v3/{h2,postgresql,mysql,oracle}.sql`: v3 DDL (research R2, the released layout of v3.0.3 with `travako_server`) and a loader `V3Fixture.kt` for 20 representative jobs (cron, repeat, one-time, all four states, empty/NULL param values, two server keys, a prefix variant)

## Phase 2: Foundational (blocks every story)

- [x] T005 `ScheduleConverterTest.kt` then `ScheduleConverter.kt`: cron, `<n>ms` to ISO-8601, ONCE instant, DST gap and overlap, bad interval (`data-model.md V4Job.schedule_type`, `V4Job.schedule_expr`, `V4Job.schedule_zone`)
- [x] T006 [P] `ParamFolderTest.kt` then `ParamFolder.kt`: NULL becomes `""`, JSON escaping, 65,535-byte limit skip (`data-model.md V4Job.params`)
- [x] T007 `JobConverterTest.kt` then `JobConverter.kt` and `V3Job.kt`: the full field and state maps, every skip reason, deterministic id (`data-model.md V4Job.id`, `V4Job.status`, `V4Job.next_fire_at`, `V4Job.handler`, `V4Job.cluster_name`, `V4Job.job_key`)
- [x] T008 [P] `MigrationReportTest.kt` then `MigrationReport.kt`: counts, ordering, format of `contracts/report-format.md`, file output

## Phase 3: US3 Create v4 tables on a new install (P2; comes first because the others need the tables)

**Test**: an empty database and a v4-only database end with the v4 tables and indexes and no error.

- [x] T009 [US3] `CreateTablesChangelogTest.kt` (H2) then `v4.0.0/10-create-v4-tables.xml`: tables and the four indexes of design 9.1/9.2, prefix aware, `MARK_RAN` guards; second run changes nothing
- [x] T010 [US3] master changelog `travako-changelog-master.xml`: properties `travako.zone`, `travako.batch-size`, `travako.report-file`; includes in the order of `contracts/migration.md`
- [x] T011 [P] [US3] `CreateTablesContainersTest.kt`: the same on PostgreSQL, MySQL, Oracle (Testcontainers; skipped without Docker as in spec 002)

## Phase 4: US2 Migrate safely (P1)

**Test**: no zone halts with no change; a partial failure then a re-run gives the full result without duplicates.

- [x] T012 [US2] `ZoneAndLayoutCheckTest.kt` then `ZoneAndLayoutCheck.kt` and `v4.0.0/00-preconditions.xml`: empty/invalid zone with rows halts before any change; new install passes; table without `server_key` halts with the layout message (research R3, R5)
- [x] T013 [US2] `NoZoneTest.kt` (SC-006): after the halt, v3 tables unchanged and no v4 table exists
- [x] T014 [US2] `V3JobReaderTest.kt` then `V3JobReader.kt`: batches by `uuid`, one `IN` query for the params of a batch, prefix on read (research R10)
- [x] T015 [US2] `V4JobWriterTest.kt` then `V4JobWriter.kt`: insert-if-absent by `(cluster_name, job_key)`, JDBC batch, prefix on write (research R4)
- [x] T016 [US2] `MigrateV3JobsTest.kt` then `MigrateV3Jobs.kt` and `v4.0.0/20-migrate-v3-jobs.xml`: batch loop, commit per batch, `runInTransaction="false"`, one run-start instant, report logging
- [x] T017 [US2] `RerunTest.kt` (SC-002) and `PartialFailureTest.kt`: a writer that fails in batch 2; the re-run completes; table dumps equal to a clean run
- [x] T018 [US2] `DropV3Test.kt` then `v4.0.0/90-drop-v3.xml`: context `drop-v3` removes the six v3 tables only when the migration is recorded as run; off by default; v3 tables untouched without the context (FR-008, research R6)

## Phase 5: US1 Carry jobs over (P1)

**Test**: the 20-job set migrates at 100% with equal key, handler, schedule, params and state map.

- [x] T019 [US1] `RepresentativeJobsTest.kt` (H2, SC-001): assert each of the 20 fixtures against the maps of `data-model.md`; includes two server keys, a prefix run, empty params, running one-time job
- [x] T020 [US1] `EngineLoadsMigratedJobsTest.kt` (test scope uses `travako-core-store-exposed` and `travako-engine`): the migrated database opens with the v4 store and engine; schedules and params survive
- [x] T021 [P] [US1] `RepresentativeJobsContainersTest.kt`: T019 on PostgreSQL, MySQL, Oracle
- [x] T022 [P] [US1] `LargeMigrationTest.kt` tagged `slow`: 100,000 jobs on H2 and PostgreSQL; print the time (SC-003)

## Phase 6: US5 Migration report (P3)

- [x] T023 [US5] `ReportEndToEndTest.kt`: a run with skipped (too-long key, huge params, unknown status) and state-changed jobs produces counts and lines as `contracts/report-format.md`; `found = migrated + skipped`

## Phase 7: US4 Upgrade guide (P2)

- [x] T024 [US4] `GuideCoverageTest.kt` with fixture `src/test/resources/v3/public-surface.txt` (v3 public types, settings and modules from commit `e201c8f`): fails when one is missing from the guide (SC-005)
- [x] T025 [US4] `docs/upgrade-v3-to-v4.md` following `contracts/upgrade-guide-outline.md`; link it from `README.md`; stop-all-nodes and no-rolling-upgrade statements in step 1 (FR-010, FR-011)
- [x] T026 [US4] Write the measured 100,000-job time from T022 into guide section 7 (QC measured it in round 1: H2 35 s, PostgreSQL 86 s, MySQL 16 s, Oracle 8 s)

## Phase 8: Polish

- [x] T027 [P] `docs/design/v4-design.md` 4.1 and 15.3: record the provided `liquibase-core` dependency, the report file parameter, the deterministic ids and the layout check; keep section 15 consistent with research R3 to R9
- [x] T028 [P] Update `specs/004-v3-data-migration/` quickstart steps with the actual commands if they changed
- [ ] T029 Run `mvn verify` for the whole reactor (QC): detekt limits, Enforcer, ArchUnit all green; record results in the implementation report

## Dependencies

Phase 1, then 2, then 3 (tables), then 4, then 5, 6, 7. T022 feeds T026. T027 after all code. Parallel: T002 T003 T004;
T006 T008; T011; T021 T022.

## Implementation strategy

MVP is Phases 1 to 5 minus the container and slow tests (T011, T021, T022): H2 proves the maps and the re-run. Add the
container runs, then the report and guide. Each class stays inside the constitution limits; if `MigrateV3Jobs` nears the
10-function limit, move the batch loop into its own class rather than raising a limit.

## Implementation notes (as built; nothing was run)

- Owner decision D5 (changed in round 2): the migration reads the released v3 layout (`server_uuid` + `travako_server`,
  joined) and also a `server_key` column, never alters a v3 table; `travako-changelog-server-key.xml` is deleted and
  `replace-server-with-server-key.xml` is untouched and unreferenced (T010, T025, T027).
- Round 2 (QC NOT PASS, `.handoffs/004-round2.brief.md`): test compile error and `<output>` element fixed and every
  changelog checked against the XSD (`ChangelogSchemaTest`); `V3Layout`, `V3Inspector`, `DropGuard`; the prefix underscore
  and the stop when a zone or prefix finds no v3 table (`travako.new-install` skips it); drop order for MySQL; the report is
  published on a part-way failure (`PARTIAL`); fixture from the v3.0.3 table classes (`V3Ddl`); the Exposed params
  CLOB is read inside the transaction (`UnpooledParamsTest`); the guide gained `travako-engine-cleanup` and the
  100,000-job times.
- T004: the v3 fixtures are `V3Schema.kt` (one Kotlin object, types per database) instead of four SQL files.
- T009, T011, T013, T017, T018, T019, T021, T022, T023: written as contract groups in `*Contract.kt`
  (`InstallContract`, `RepresentativeContract`, `RefusalContract`, `RerunContract`, `ScaleContract`) and run on H2,
  PostgreSQL, MySQL and Oracle by the 20 one-line classes of `MigrationOnDatabasesTest.kt`; the 20-job set and the
  report test are in `RepresentativeContract`.
- T018: the clean-up is switched on by the parameter `travako.drop-v3=true`, not by a context (research R6).
- Added unit tests for classes that had none in the plan: `MigrationSettingsTest`, `ReportPublisherTest`.
- Round 3 (QC round 2 NOT PASS, `.handoffs/004-round3.brief.md`): `MigrateV3Jobs` implements `CustomChangeChecksum` (constant, so
  any later parameters pass validation; `LaterRunsContract`); both drop guards are `runAlways` and `dropTable` has no
  cascade (`RerunContract` two-run flow); `ForeignKeys` reads Oracle catalog views and REFERENCES grants; a v3 job table
  under another prefix halts always (`V3Inspector.tablesEndingWith`, `Refusals`); the test and detekt fixes (the project
  detekt run on the module is clean).
- Fix round after the code review (`.handoffs/006-fix.brief.md`, owner decision D8): interval jobs become `FIXED_DELAY`
  (`ScheduleConverter`); a weekday field that v4 reads differently (a range or step touching 0 or 7, `*/2`, `SUN/2`, `7-x`) is written as the exact days Spring runs on (`CronRewrite`, a `WARN` note, compared with Spring `CronExpression` in `CronRewriteTest`); class names
  of proxied beans are stripped of `$$...` and JDK proxies are noted (`ConversionNotes`); `travako.drop-v3` written
  other than exactly `true` stops the run (`DropGuard`).
- Open: T029 (QC runs the reactor build).
