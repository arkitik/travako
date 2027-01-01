# Research

## R1. What the check runs

**Decision**: `mvn -B --fail-at-end verify`, no `TRAVAKO_TEST_*` variables, so Testcontainers starts PostgreSQL, MySQL
and Oracle. Job timeout 30 minutes; `permissions: contents: read`; surefire reports uploaded when it fails; a newer
push cancels the older run.

**Rationale**: it is the command the constitution requires, and detekt, Enforcer and ArchUnit already run inside it.
Missing Docker already fails the tests (`Containers.gate`), so a database cannot be skipped silently in mode `all`.

**Alternatives**: the `fast` profile (skips MySQL and Oracle, where this project's deadlocks showed); service
containers passed through the variables (a second way to set databases up); one job per database (faster, more YAML;
use only if the 30 minutes are exceeded).

**Not included**: tests tagged `slow` (`ScaleContract` in liquibase), excluded by the default build.

## R2. Workflow file

**Decision**: new `verify.yml` on `pull_request`, also called by `release-trigger.yml` before the job that holds the
secrets; `compile-check.yml` is deleted.

**Rationale**: `compile-check.yml` has only `tags-ignore` under `push`, so GitHub never runs it for branch pushes.
Without `pull_request` it would run for tags only.

**Alternative**: also verify every branch push (every push would then start three databases).

## R3. How a change stays narrow (M1)

**Decision**: `updateSchedule` and `updateParams` on `JobStore` (see [contracts/job-store.md](./contracts/job-store.md)).

**Rationale**: the race comes from writing back a spec read earlier. Writing only the named columns removes it, and
neither operation can insert.

**Alternatives**: a new `OnConflict` value with an expected version and an engine retry loop (a spec-only write does
not raise the version, so two of them would not detect each other); a lock around read and write (no lock exists
across nodes).

**Start-up sync (N6, built)**: it is also read-then-write. A declaration without params sets `NewJob.keepParams`, so
the store does not write that column on an existing row. Rejected: a conditional update with a version and a retry
loop, which needs more code for the same result.

## R4. Which row an update names

**Decision**: read the row's `id`, then update by `id` with the conditions that must still hold.
**Rationale**: design 6.4 and bug 16: updates found through secondary indexes deadlock on MySQL.

## R5. Pause on release (M2)

**Decision**: one update with `CASE`: `status` becomes `PAUSED` when `pause_requested = 1`, else `WAITING`; the flag
becomes 0. `status` is assigned before the flag, because MySQL evaluates assignments left to right.

**Alternative**: two updates split by the flag. A pause arriving between them leaves the row `RUNNING`.

## R6. Flags left by earlier builds

**Decision**: claim, pause and resume set `pause_requested = 0`. A `WAITING` or `PAUSED` row never has a real request,
since those switch directly. No migration.
