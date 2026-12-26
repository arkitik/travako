# Research: v3 Data Migration

Decisions the spec and design leave open. Each has a default; those marked **owner** are in the planning report for
confirmation and can change without changing the rest. Nothing was built or run.

## R1. Mechanism: Liquibase changesets plus one `customChange` (owner, medium)

- **Decision**: Follow design 15.3: XML changesets create the tables and drop the old ones; a Java/Kotlin
  `customChange` (`MigrateV3Jobs`) copies the jobs and folds the params, in batches. `liquibase-core` is added to
  `travako-liquibase` with **provided** scope; the jar keeps no runtime dependency (design 4.1 "none at runtime").
- **Rationale**: Design already says so; the operator needs no new tool; the same run serves new installs (tables only)
  and upgrades; it works on all four databases through JDBC.
- **Alternatives**: a stand-alone command-line migrator (a new artifact: not in the design); pure SQL (cannot fold params
  or convert zones portably, the reason design 15.3 step 3 exists).
- **Why flagged**: the design says "none at runtime"; a provided dependency keeps that true but is a new compile-time
  dependency of the module.

## R2. v3 table layout used as the source

- **Decision** (changed in round 2, owner decision D5: the first version assumed a layout that was never released): the
  source is the **released** v3 (tags `v3.0.3` and `v2.4.5`), taken from the Exposed table classes of those tags
  (`travako-core-entity-exposed-*`), not from history in between. `travako_job_instance`: `uuid`, `creation_date` (from the
  radix base table), `job_key` (255), `job_class_name` (255), `job_status` (`WAITING`, `RUNNING`, `DOWN`, `DONE`),
  **`server_uuid`** (foreign key to `travako_server.uuid`), `job_trigger` (255), `job_trigger_type` (`CRON`, `DURATION`),
  `runner_uuid`, `last_running_time`, `next_execution_time` (local `datetime`, nullable), `single_run` (boolean; CHAR(1) on
  Oracle, read as text or number or boolean). `travako_server`: `uuid`, `server_key` (unique), `creation_date`.
  `travako_job_instance_param`: `job_uuid`, `field_key` (255), `field_value` (255, **nullable**), unique `(job_uuid,
  field_key)`. The other v3 tables (`travako_scheduler_runner`, `travako_leader`, `travako_job_event`,
  `travako_runner_job_event_state`) are only dropped by the opt-in clean-up. The reader **detects the layout** from the
  job table's columns: `server_uuid` means the released layout (join with `travako_server`), `server_key` means the job table has
  the cluster itself (the read is the same without the join); neither is "not a v3 job table". Test fixtures create the v3
  DDL from one Kotlin class (`V3Ddl`, used by `V3Schema`) with the type of each database.
- **Rationale**: the released shape is what real databases have; the first implementation refused every one of them.
- **Alternatives**: a second changelog that converts to `server_key` (it altered v3 tables and failed on H2: rejected, R5).

## R3. Zone (FR-003, SC-006)

- **Decision**: Liquibase parameter `travako.zone` (the v3 JVM default zone id, e.g. `Asia/Amman`). Default value empty.
  `ZoneAndLayoutCheck` (a custom precondition, `onFail="HALT"`) is the **first** changeset of the v4 part, before any
  table is created, so a refusal changes nothing. It fails when: the v3 job table exists with at least one row and the
  zone is empty or not a valid `ZoneId`; or the layout cannot be read (R5); or a zone or a prefix is set and no v3 job table matches the prefix (the operator expects jobs; `travako.new-install=true` skips this stop). Round 3: a v3 job table under any other prefix halts always, also with new-install; the migrate change set uses `CustomChangeChecksum` with a constant so later runs with other parameters pass; the drop guards are `runAlways` and the drops have no cascade. A database with no v3
  job table (new install) or an empty one passes without a zone.
- **Rationale**: Every row with a time needs the zone (cron, once, next due), a new install must not need it (US3).
  A zone is required whenever there is data to convert, even if every row happens to be fixed-rate with a null time,
  because the rule must be simple and predictable.
- **Alternatives**: require it always (breaks US3 acceptance 1); default to UTC (silently wrong times: rejected by FR-003).

## R4. Re-run safety and identity (FR-007, SC-002)

- **Decision**: Per v3 job, insert into `travako_job` only when no row with the same `(cluster_name, job_key)` exists;
  an existing row is left untouched and counted as skipped (reason `already present`) in the report. The v4 `id` is
  `UUID.nameUUIDFromBytes("<cluster>/<key>")` (deterministic), so two runs on copies of one database give the same rows.
  The `customChange` sets `runInTransaction="false"` and commits after each batch; a failure leaves the rows of earlier
  batches in place and the changeset unrecorded, so the next run continues with the rest.
- **Rationale**: Insert-if-absent plus the unique key means no duplicates by construction; deterministic ids make the
  "identical database" claim literal; per-batch commit bounds memory and lock time on 100,000 rows (FR-009).
- **Alternatives**: one big transaction (rolls back everything on failure but holds locks and memory; fails SC-003 on
  Oracle undo space); upsert (could overwrite a v4 job already edited by hand).

## R5. Layout check and the existing server-key changelog (owner decision D5, changed in round 2)

- **Decision**: the migration reads the released v3 layout by joining `travako_job_instance` with `travako_server`, also
  accepts a job table with a `server_key` column, and **never alters a v3 table** (FR-008). `v4.0.0/replace-server-with-server-key.xml`
  is left untouched and is not referenced by any changelog (the new `travako-changelog-server-key.xml` of round 1 is deleted).
  The precondition (`ZoneAndLayoutCheck`) halts, before anything is created, when the job table has neither column, when a
  column or table the reader needs is missing (naming it), when the zone is missing for rows, and when a zone or a prefix is
  set and no v3 job table of that prefix exists (naming the tables looked for, and, for a prefix without the underscore
  that v3 adds, the hint `app_`).
- **Rationale**: round 1 assumed a `server_key` column that no released version has, so it refused every real v3 database,
  and the step that was meant to convert alters v3 tables and failed part-way on H2 (a constraint that already existed).
- **Consequence**: no preparation step for any v3 database; existing users of the master changelog who relied on it
  converting 3.x schemas lose that (release note).
- **Alternatives**: keep a converting step (alters v3 tables; rejected).

## R6. Clean-up (owner, low)

- **Decision**: off by default and switched on by the **parameter** `travako.drop-v3=true` (not by a Liquibase
  context). It drops `travako_leader`, `travako_job_event`, `travako_runner_job_event_state`,
  `travako_job_instance_param`, `travako_job_instance`, `travako_scheduler_runner` (design 15.3 step 4), each with a
  `tableExists` precondition. A guard change set halts the run when the parameter is set but the migration change set
  has not run (`changeSetExecuted`).
- **Why a parameter**: a Liquibase run with no `--contexts` runs **every** change set, including those tagged with a
  context, so a `drop-v3` context alone would drop the v3 tables on a default run (data loss). With the parameter
  undefined every drop change set is skipped (`onFail="CONTINUE"`, evaluated again next run). This differs from the
  wording "context `drop-v3`" of design 15.2/15.3, which is updated.
- **Why flagged**: it deletes data; it is opt-in and per design, so it is not a blocker.
- **Alternatives**: no clean-up at all (the design lists it); a context plus the parameter (two switches, no gain).

## R7. Public surface

- **Decision**: Two public classes, `MigrateV3Jobs` (implements `liquibase.change.custom.CustomTaskChange`) and
  `ZoneAndLayoutCheck` (implements `liquibase.precondition.CustomPrecondition`), because Liquibase instantiates them by
  class name through a public no-argument constructor. Everything else is `internal`. Their only inputs are changeset
  parameters (`tablePrefix`, `zone`, `batchSize`, `reportFile`).
- **Rationale**: Explicit API mode needs them public; the rest has no reason to be. This is **not** a change to the
  protocol, the store SPI or the engine.
- **Alternatives**: SQL-only changesets (no public class; see R1).

## R8. Conversions (data-model.md has the tables)

- **Decision**: As the spec and design 15.3, plus these defaults:
  - `DURATION` stored as `<millis>ms` becomes `FIXED_DELAY` (decision D8: v3 built `PeriodicTrigger(duration)` without fixed rate), `schedule_expr = Duration.ofMillis(n).toString()`
    (ISO-8601, e.g. `PT30S`), `initial_delay_ms = 0`. An unparseable value skips the row (reason `bad interval`).
  - `single_run = true` becomes `ONCE` whatever the trigger type; `schedule_expr` is the instant of
    `next_execution_time` converted with the zone (`ZonedDateTime.ofLocal`); when null, "now" at the start of the run.
  - Cron: `schedule_expr` copied as is, `schedule_zone` = the zone. A Spring-6.1-only expression (`L`, `W`, `#`, `@daily`)
    is still **copied**; it is reported as a warning (design 15.4 says the v4 parser does not support it, so the job will
    be refused by the v4 engine; the operator sees this before starting v4).
  - Local to UTC: `ZonedDateTime.ofLocal(local, zone, null)`: a time in a DST gap moves forward by the gap, a time in an
    overlap takes the earlier offset (the Java default). Documented in the guide.
  - `RUNNING` and `WAITING`/`DOWN` as spec FR-005; `DONE` keeps `next_fire_at = null`. A v3 status not in the list skips
    the row (reason `unknown status`).
  - v4 fields without a v3 source: `max_attempts = 1`, `backoff_ms = 30000`, `timeout_ms = null`,
    `misfire_policy = FIRE_NOW`, `attempt = 0`, `version = 0`, `pause_requested = 0`, `owner`/`lease_until`/`last_error`
    null; `last_fire_at` = `last_running_time` converted; `created_at`/`updated_at` = the v3 creation date converted, or
    now when null. All equal the JobSpec defaults of design 5.3.
  - Param `NULL` value becomes `""` (FR-006 "empty values"); a job whose encoded params exceed 65,535 bytes, a key over
    190 characters, a handler over 190 characters (`class:` + class name) or a cluster over 100 is **skipped and
    reported with the field**, never cut (spec edge case).
  - A v3 `server_key` is the v4 cluster as is (two server keys give two clusters).
- **Rationale**: Fills the gaps without a new decision; each line comes from the spec, the design, or the v4 defaults.

## R9. Where the report goes (owner, low)

- **Decision**: The report is written to the Liquibase log at INFO (counts) and WARN (one line per skipped job and per
  state change), and, when the parameter `travako.report-file` is set, also to that file in the format of
  [contracts/report-format.md](./contracts/report-format.md). No report table.
- **Rationale**: Liquibase has no output channel for a changeset; a table would be a new table not in design 9.
- **Alternatives**: a `travako_migration_report` table (a data-model change beyond the design).

## R10. Batch size and the 100,000-job claim

- **Decision**: `batchSize` parameter, default 500 jobs per batch (read in key order by v3 `uuid`, params fetched with one
  `IN` query per batch: no N+1). Insert with JDBC batch. The 100,000-job time is measured on H2 and PostgreSQL once and
  written in the guide, labelled with the machine; the test is tagged `slow`.
- **Rationale**: Keeps memory flat and the lock short; the number is a documented measurement, as SC-003 asks.

## R11. Upgrade guide location and checks (US4, SC-005)

- **Decision**: `docs/upgrade-v3-to-v4.md`, linked from the README. A test (`GuideCoverageTest`) reads a list of v3
  public types, settings and modules (a fixture file made from the v3 sources at commit `e201c8f`) and fails when one is
  missing from the guide's mapping table. The behaviour-change list is copied from design 15.4 and stays in sync with
  the release notes of phase 5.
- **Rationale**: SC-005 asks for 100% coverage; a test makes it checkable.
