# Tasks: Checked Pull Requests and Safe Job Changes

**Input**: [plan.md](./plan.md), [spec.md](./spec.md), [research.md](./research.md), [data-model.md](./data-model.md),
[contracts/job-store.md](./contracts/job-store.md), [quickstart.md](./quickstart.md)

**Tests**: required (constitution V). In each story write the tests first and see them fail.

**Rules for every task**: push, pull request and commit only with the owner's approval. Never create, start, stop or
remove a database container; load settings with `set -a; . .handoffs/env/db.env; set +a` without printing them; one test
run at a time. Run `graphify update .` after changing code.

**Paths**: `TCK` = `travako-core/travako-core-tck/src/main/kotlin/io/arkitik/travako/store/tck`,
`SPI` = `travako-core/travako-core-store/src/main/kotlin/io/arkitik/travako/store`,
`EXP` = `travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed`,
`MEM` = `travako-core/travako-core-store-memory/src/main/kotlin/io/arkitik/travako/store/memory`
(`EXP-TEST`, `MEM-TEST`: the same packages under `src/test/kotlin`).

## Phase 1: Setup

- [ ] T001 Run `mvn -B verify` with the shared databases and note the test, failure and skip counts from `**/target/surefire-reports/TEST-*.xml` as the baseline in `specs/005-ci-verify-safe-job-changes/quickstart.md`

No foundational tasks: the three stories need no shared groundwork.

## Phase 2: User Story 1 - A broken change cannot look mergeable (P1, M9) - MVP

**Goal**: every pull request runs the full default verification.
**Independent test**: quickstart.md "M9".

- [X] T002 [US1] Create `.github/workflows/verify.yml`: on `pull_request`; `permissions: contents: read`; concurrency group per ref with cancel-in-progress; one `ubuntu-latest` job with `timeout-minutes: 30`; checkout, Temurin JDK 21 with Maven cache; `mvn -B --fail-at-end verify` with no `TRAVAKO_TEST_*` variables; upload `**/target/surefire-reports/` when it fails (research.md R1, R2)
- [X] T003 [US1] Delete `.github/workflows/compile-check.yml`: without `pull_request` it would run for tag pushes only (research.md R2)
- [ ] T004 [US1] With approval, commit as `ci:`, push and open the pull request; read the run's log, confirm no database is `SKIPPED` and note its duration in `specs/005-ci-verify-safe-job-changes/quickstart.md`
- [ ] T005 [US1] Fix what fails only with test-started containers (likely `EXP-TEST/SharedDatabase.kt`, `EXP-TEST/ExposedOracleContractTest.kt`, `travako-liquibase/src/test/kotlin/io/arkitik/travako/liquibase/MigrationTargets.kt`) until the check passes; if it exceeds 30 minutes, tell the owner before splitting the job
- [ ] T006 [US1] With approval, on a throwaway branch: break one assertion, then exceed the function size limit; confirm each run fails and names the test or rule; delete the branch

**Checkpoint**: SC-001 to SC-003 shown. Making the check required is the owner's repository setting.

## Phase 3: User Story 2 - A job change never undoes another one (P2, M1)

**Goal**: schedule and params changes are narrow and never create a job.
**Independent test**: `JobChangeContract` passes on every store.

### Tests

- [X] T007 [US2] Write `TCK/JobChangeContract.kt` asserting rules 1 to 5 of contracts/job-store.md and every row of data-model.md "Schedule and params changes" (include a `DONE` job, a `PAUSED` job, a `RUNNING` job completed afterwards, and `last_fire_at` when the time moves onto it); register it as an inner class in `TCK/TravakoStoreContract.kt`. (Built: the two races are in `TCK/JobChangeRaceContract.kt`)
- [X] T008 [P] [US2] In `travako-engine/src/test/kotlin/io/arkitik/travako/engine/JobAdminTest.kt` add: a delete landing between the engine's read and its write leaves no job (wrap the `JobStore`), for `reschedule` and `updateParams`; an invalid schedule or blank params key is still rejected. (Built: the races are in `JobChangeRaceTest.kt`, the rejected values in `JobAdminTest.kt`)
- [X] T008a [P] [US2] Tests for FR-012: `TCK/JobSpecUpdateContract.kt` (an upsert with `keepParams`) and `travako-engine/src/test/kotlin/io/arkitik/travako/engine/DeclaredJobSyncTest.kt` (params changed between the sync's read and write)

### Implementation

- [X] T009 [US2] Add `updateSchedule` and `updateParams` with KDoc to `SPI/JobStore.kt`, signatures as in contracts/job-store.md
- [X] T010 [US2] Create `MEM/JobChange.kt` (object holding the row transitions) with `MEM-TEST/JobChangeTest.kt`: move `created`, `updated` and `pausedState` out of `MEM/InMemoryJobStore.kt`, add the schedule change of data-model.md, and implement both operations in `InMemoryJobStore`
- [X] T011 [P] [US2] Create `EXP/JobChanges.kt` with `EXP-TEST/JobChangesTest.kt`: read the row's id, then update by id (research.md R4). `updateParams` writes params and `updated_at`. `updateSchedule` writes only the schedule columns and the state of data-model.md, conditional on the status and schedule read, looking again when it matches no row (as `EXP/JobUpserts.kt` does)
- [X] T012 [US2] Create `EXP/JobSpecColumns.kt` with `EXP-TEST/JobSpecColumnsTest.kt`: move `fill` out of `EXP/JobRowMapper.kt` and split it into the schedule, params and remaining columns; update its callers (`fillNew`, `EXP/JobUpserts.kt`); delegate both operations from `EXP/ExposedJobStore.kt` to `JobChanges`. (Built simpler: no `JobSpecColumns`; `ScheduleColumns.writeTo` is shared by `JobRowMapper.fill` and `JobChanges`)
- [X] T012a [US2] Add `NewJob.keepParams` and honour it in `EXP/JobRowMapper.kt` (`fill`), `EXP/JobUpserts.kt` and `MEM/InMemoryJobStore.kt`; `declare` sets it for a declaration without params
- [X] T013 [US2] In `travako-engine/src/main/kotlin/io/arkitik/travako/engine/JobAdmin.kt` make `reschedule` compute the first fire and call `updateSchedule`, and `updateParams` validate through `spec.copy` and call `updateParams`; both return the job read afterwards, or null. `declare` keeps `updateSpec`, which now passes `keepParams`
- [X] T014 [US2] Add to `EXP-TEST/LockOrderScenarios.kt` a case racing each new operation with `complete` on MySQL, and extend `UpdateShapeScenarios` so their updates name rows by id only
- [X] T015 [US2] Update the `JobStore` listing and the reschedule/updateParams text in `docs/design/v4-design.md`; note the two new methods for custom stores in `docs/release-notes-4.0.0.md`
- [X] T016 [US2] Run `mvn -B verify` with the shared databases; compare with the T001 baseline; commit as `fix(store)!:`

## Phase 4: User Story 3 - A pause stays a pause (P3, M2)

**Goal**: a requested pause applies however the run ends, once.
**Independent test**: `PauseReleaseContract` passes on every store.
**Depends on**: T010 (the same in-memory files).

### Tests

- [X] T017 [US3] Write `TCK/PauseReleaseContract.kt`: for reclaim, deregister and register-again, a requested pause gives `PAUSED` with the flag cleared, and no request gives `WAITING`; for `complete` with success, retry and skip that leave a next run it gives `PAUSED`, and with no next run it gives `DONE` or `FAILED` with the flag cleared; resume then one run ends `WAITING`; pause then resume during a run then release ends `WAITING`; a released `Once` or `Skip` job still runs after resume; register it in `TCK/TravakoStoreContract.kt`
- [X] T018 [US3] In `EXP-TEST/RepairStateScenarios.kt` and `MEM-TEST/JobChangeTest.kt` add: a row seeded with `pause_requested = 1` while `WAITING` or `PAUSED` (as an earlier build left it) is not paused again after resume and one run

### Implementation

- [X] T019 [P] [US3] In `EXP/JobReleases.kt` set `status` with a `CASE` on `pause_requested` (`PAUSED` or `WAITING`), assigned before the flag is set to 0, in the same update (research.md R5)
- [X] T020 [P] [US3] Set `pause_requested = 0` in the claim update in `EXP/Won.kt` and in the direct switch in `EXP/JobPauses.kt`
- [X] T021 [P] [US3] Apply the same three rules in `MEM/InMemoryState.kt` (`released`), `MEM/InMemoryClaimStore.kt` (`claim`) and `MEM/JobChange.kt` (switch)
- [X] T022 [US3] State the pause rules of data-model.md "Pause transitions" in `docs/design/v4-design.md` (state diagram text and `pause_requested` column)
- [X] T023 [US3] Run `mvn -B verify` with the shared databases; commit as `fix(store)!:` (custom stores must pause on release)

## Phase 5: Polish

- [ ] T024 Add concurrent reschedule, params change, pause and resume to `.handoffs/cycle-test/src/main/kotlin/Stress.kt`, install the current jars with `mvn -B install -DskipTests`, then run `.handoffs/cycle-test/fix-stress.sh` once and confirm no deadlock or store error
- [ ] T025 Note in `specs/005-ci-verify-safe-job-changes/quickstart.md` that M9, M1 and M2 are fixed, with their commits, and run `graphify update .`
- [ ] T026 With approval, push; confirm the pull request check passes on the final state

## Dependencies and order

- T001 first. US1 before the others so that they are checked (not a code dependency).
- US2: T007, T008 → T009 → T010, T011 → T012 → T013 → T014 → T015 → T016.
- US3 after T010: T017, T018 → T019, T020, T021 → T022 → T023.
- Polish last.

## Parallel opportunities

- US1: none (one workflow, then its runs).
- US2: T008 beside T007; T011 beside T010.
- US3: T019, T020 and T021 touch different files.

## Implementation strategy

Deliver US1 alone first: it is the MVP and protects everything after it. Then US2, then US3, each as its own commit.
If US1 waits for push approval, US2 and US3 can be built and checked locally meanwhile.
