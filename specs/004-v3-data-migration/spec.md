# Feature Specification: Migration from v3

**Feature Branch**: `004-v3-data-migration` (spec directory name; no git branch has been created)

**Created**: 2026-12-24

**Status**: Draft

**Input**: User description: "Give existing v3 users a safe way to move to v4: carry their stored jobs, schedules and parameters over, ship the v4 table definitions, and publish an upgrade guide with the code-level mapping and every behaviour change. Technical source: `docs/design/v4-design.md`, section 15."

## User Scenarios & Testing *(mandatory)*

The people served are **operators** who run v3 today and **application developers** who must port their job code. This
feature builds on specs 001 to 003.

### User Story 1 - Carry my existing jobs over (Priority: P1)

An operator stops the v3 nodes, runs the migration once, starts v4 nodes, and finds every job that was in the database
still there, with the same key, the same schedule, the same parameters, and a sensible state, and running as before.

**Why this priority**: Without it, every user must rebuild their jobs by hand; it decides whether anyone upgrades.

**Independent Test**: Build a v3 database with representative jobs (cron, fixed delay, one-time, with and without
parameters, in every state), run the migration, start the v4 scheduler, and compare each job.

**Acceptance Scenarios**:

1. **Given** a v3 database with jobs, **When** the migration runs with the required time-zone setting, **Then** every
   job exists in v4 with the same key and the equivalent schedule.
2. **Given** a v3 job with a cron schedule, **When** it is migrated, **Then** the zone given to the migration is stored
   with the schedule, and the next due moment is converted correctly.
3. **Given** a v3 job with a repeat interval, **When** it is migrated, **Then** it becomes a fixed-delay job with the
   same period (v3 ran repeat intervals with a fixed delay; owner decision D8).
4. **Given** a v3 job with parameters, **When** it is migrated, **Then** all parameters (including empty values) are
   present in the v4 job.
5. **Given** a v3 job that was running, down or done, **When** it is migrated, **Then** running and down jobs become
   waiting and due now, and done jobs stay done.
6. **Given** a v3 job that names a job class, **When** it is migrated, **Then** its handler is that class name in the
   class-handler form, so a ported job class with the same name runs it.

---

### User Story 2 - Migrate safely (Priority: P1)

The migration refuses to run when it could do harm, can be repeated without duplicating data, and never removes v3
data unless the operator asks for it.

**Why this priority**: A migration that can lose or duplicate jobs is worse than none.

**Independent Test**: Run the migration without the zone setting, twice in a row, and with v3 nodes still marked as
running, and check each outcome.

**Acceptance Scenarios**:

1. **Given** no time-zone setting, **When** the migration runs, **Then** it stops before changing anything and says
   what is missing.
2. **Given** a migration that has already run, **When** it runs again, **Then** no job is duplicated or changed.
3. **Given** the default settings, **When** the migration finishes, **Then** all v3 tables are still present and
   unchanged.
4. **Given** the operator enables the clean-up option, **When** the migration finishes, **Then** the v3 tables are
   removed.
5. **Given** an ongoing migration that fails part-way, **When** it is re-run, **Then** it completes without
   duplicates.

---

### User Story 3 - Create the v4 tables on a new install (Priority: P2)

A new user, or a test environment, creates the v4 tables from a shipped, versioned script, with the same optional
table-name prefix used by the store.

**Why this priority**: v3 never shipped a baseline schema; v4 owns its schema through one script that works for both
new installs and upgrades.

**Independent Test**: Run the script on an empty database on each supported database and run the store contract suite
against the result.

**Acceptance Scenarios**:

1. **Given** an empty supported database, **When** the script runs, **Then** the tables and indexes exist and the
   store passes the contract suite.
2. **Given** a table-name prefix setting, **When** the script runs, **Then** all tables use the prefix, matching the
   store's prefix setting.
3. **Given** a v3 database, **When** the script runs, **Then** v4 tables are created beside the v3 tables without
   touching them.

---

### User Story 4 - Port my code with a guide (Priority: P2)

A developer reads one upgrade guide that lists, for every v3 type and setting, what to use in v4, and lists every
change in behaviour, so that no surprise reaches production.

**Why this priority**: The data moves automatically but the code does not; the guide is how developers port it.

**Independent Test**: Port the v3 sample application following only the guide, and check that it runs.

**Acceptance Scenarios**:

1. **Given** the guide, **When** a developer looks up a v3 job type, registry call, setting or module, **Then** it
   names the v4 replacement, or says there is none and why.
2. **Given** the guide, **When** a developer reads the behaviour changes, **Then** each is listed: cron zone default,
   missed runs not replayed, one-time job attempts, no overlapping runs, supported schedule kinds, cron syntax.
3. **Given** the upgrade steps, **When** an operator follows them, **Then** they include stopping every v3 node, and
   say that a rolling upgrade across the major version is not supported.

---

### User Story 5 - Know what was migrated (Priority: P3)

The migration reports how many jobs it found, migrated, skipped (and why), and changed in state, so that the operator
can check the result.

**Why this priority**: Confidence for the operator; not needed for correctness.

**Independent Test**: Migrate a database with one damaged job record and check the report.

**Acceptance Scenarios**:

1. **Given** a finished migration, **When** the operator reads the report, **Then** the counts add up to the number
   of v3 jobs.
2. **Given** a job that cannot be converted (for example a damaged schedule), **When** the migration runs, **Then** it
   is skipped with its key and the reason, and the other jobs are still migrated.

---

### Edge Cases

- A v3 job table that has neither a `server_uuid` nor a `server_key` column: the migration says it is not a v3 job table and stops.
- A table prefix: v3 itself puts an underscore after its prefix (`app` gives `app_travako_job_instance`), so the operator gives `app_`; a v3 job table under another prefix always stops the run (also with `travako.new-install=true`), and a zone or prefix with no v3 job table at all stops it too; both name what was looked for and record nothing (it never migrates nothing silently).
- Two v3 clusters (server keys) in one database: each becomes its own cluster; keys are unique per cluster.
- Table-name prefix used in v3: honoured when reading v3 tables and when writing v4 tables.
- Jobs with a next due moment in a daylight-saving gap or overlap: converted to a valid moment, documented.
- Very many jobs: migrated in batches without holding long locks.
- Parameter values longer than the v4 limit: reported and skipped for that job, not silently cut.
- A v3 one-time job already marked running: becomes waiting and due now.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST ship a versioned script that creates the v4 tables and indexes on every supported
  database, with an optional table-name prefix, usable for new installs and upgrades.
- **FR-002**: The migration MUST copy each v3 job to the v4 model: cluster from the server key, key, handler (the v3
  class name in class-handler form), schedule, parameters, state and next due moment.
- **FR-003**: The migration MUST convert cron schedules using a zone supplied by the operator, and MUST refuse to run
  without it.
- **FR-004**: The migration MUST convert repeat intervals to fixed-delay schedules with the same period (v3 ran them with a fixed delay, owner
  decision D8), and one-time
  jobs to one-time schedules.
- **FR-005**: The migration MUST map states as follows: waiting and down to waiting, running to waiting and due now,
  done to done.
- **FR-006**: The migration MUST copy all parameters of each job, including empty values, into the v4 job.
- **FR-007**: The migration MUST be repeatable without creating duplicates, and MUST be safe to re-run after a partial
  failure.
- **FR-008**: The migration MUST NOT remove or change v3 tables unless the operator enables the clean-up option.
- **FR-009**: The migration MUST process jobs in batches and report the counts of jobs found, migrated, skipped (with
  key and reason) and state-changed.
- **FR-010**: The project MUST publish an upgrade guide with the upgrade steps, the mapping from every v3 public type,
  setting and module to v4, and the list of behaviour changes.
- **FR-011**: The guide MUST state that all v3 nodes must be stopped before migrating and that rolling upgrades across
  the major version are not supported.
- **FR-012**: The migration MUST NOT depend on the scheduler engine or on any application framework.

### Key Entities

- **v3 job**: A job in the old model, with a server key, class name, trigger text and type, status, runner and
  parameters in a separate table.
- **v4 job**: A job in the new model (see spec 001).
- **Migration report**: The counts and skipped jobs of one migration run.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: In the migration test with at least 20 representative v3 jobs, 100% are migrated with equal key,
  equivalent schedule, and all parameters; none is duplicated.
- **SC-002**: Running the migration twice leaves the database identical to running it once, in 100% of test runs.
- **SC-003**: The migration of 100,000 v3 jobs completes without errors and in a time documented in the guide.
- **SC-004**: The v3 sample application, ported using only the guide, runs on v4 in under one working day.
- **SC-005**: 100% of public v3 types, settings and modules appear in the guide's mapping.
- **SC-006**: The migration refuses to run without the zone setting in 100% of test runs and changes nothing in that
  case.

## Assumptions

- Operators accept a short outage: all v3 nodes are stopped during the migration.
- The starting point is the v3 schema as released (v2.4.5 and v3.0.3): the cluster is in `travako_server` and jobs reference it by `server_uuid`. A job table with a `server_key` column of its own is read as well. The migration never alters a v3 table.
- The v3 job class names are kept when the developer ports the code, so class-handler names resolve.
- The v4 table definitions here are the schema that the database store (spec 002) expects.
- Which databases are supported is the list in spec 002.
