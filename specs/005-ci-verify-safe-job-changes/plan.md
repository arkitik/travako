# Implementation Plan: Checked Pull Requests and Safe Job Changes

**Branch**: `005-ci-verify-safe-job-changes` | **Date**: 2026-12-31 | **Spec**: [spec.md](./spec.md)

## Summary

- **M9**: a new pull-request workflow runs `mvn -B verify`, with databases started by Testcontainers.
- **M1**: two new store operations change only a job's schedule or only its params, and never insert. The engine stops
  writing a whole spec that it read earlier. The start-up sync of a declaration without params already leaves them
  alone (`NewJob.keepParams`, done ahead: N6).
- **M2**: releasing a job applies a pending pause in the same update; claim, pause and resume clear the flag.

Order: M9, M1, M2. Each is its own commit and can ship alone.

## Technical Context

**Language/Version**: Kotlin on JVM 21, Maven.
**Primary Dependencies**: Exposed (store), Testcontainers 2.0.5 (tests), GitHub Actions. No new dependency.
**Storage**: the existing `travako_job` table. No schema change.
**Testing**: JUnit; contract suite in `travako-core-tck`; `*Scenarios` on H2, PostgreSQL, MySQL, Oracle.
**Target Platform**: library; CI on `ubuntu-latest`.
**Project Type**: library.
**Performance Goals**: check result within 30 minutes (SC-003, a target that is not measured yet). No added statement
on the claim, complete or heartbeat path.
**Constraints**: constitution size limits; store updates name rows by id where they can deadlock (design 6.4).
**Scale/Scope**: one workflow, two store operations, two store implementations.

## Constitution Check

| Principle | Before research | After design |
|---|---|---|
| I. Small units | Pass | Pass. `InMemoryJobStore` would get 11 functions, so its row changes move to `JobChange`. `ExposedJobStore` reaches 10, the limit; the SQL goes to a new `JobChanges`. `JobRowMapper` has 9 functions, so writing the spec columns moves to a new `JobSpecColumns`. |
| II. Two layers, few interfaces | Pass | Pass. No new interface; two methods on the `JobStore` role. |
| III. Framework-free core | Pass | Pass. |
| IV. Correct under failure | Pass | Pass. Each change is one conditional write; release stays atomic with the pause. |
| V. Test-first, contract-verified | Pass | Pass. Contract tests first; `JobChange`, `JobChanges` and `JobSpecColumns` get their own test classes. |
| Workflow gates | **Violated today**: nothing runs `mvn verify` before merge | Fixed by M9 |

The `JobStore` change is public, so `docs/design/v4-design.md` and the release notes change in the same commit.
No complexity needs justification.

## Project Structure

```text
specs/005-ci-verify-safe-job-changes/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md
├── contracts/job-store.md
└── tasks.md                      # /speckit-tasks

.github/workflows/verify.yml      # new (M9)
.github/workflows/compile-check.yml   # pushes only
travako-core/travako-core-store/          JobStore.kt
travako-core/travako-core-store-exposed/  ExposedJobStore, JobChanges (new), JobSpecColumns (new), JobRowMapper, JobUpserts, JobReleases, JobPauses, Won
travako-core/travako-core-store-memory/   InMemoryJobStore, JobChange (new), InMemoryState, InMemoryClaimStore
travako-core/travako-core-tck/            JobChangeContract (new), PauseReleaseContract (new)
travako-engine/                           JobAdmin
docs/                                     design/v4-design.md, release-notes-4.0.0.md
```

**Structure Decision**: existing modules; no new module.

## Risks

- **M9 cannot be proven locally.** Running the tests with their own containers would break the rule that databases are
  deployed once and never by an agent. It is proven on a pull request, which needs a push you approve.
- The container path has never run; expect test fixes (Oracle's start and administrator login most likely).
- Time on the hosted runner is unknown.
- A custom `JobStore` outside this repository must add the two methods.
