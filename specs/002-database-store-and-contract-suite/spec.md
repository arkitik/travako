# Feature Specification: Database Store and Contract Suite

**Feature Branch**: `002-database-store-and-contract-suite` (spec directory name; no git branch has been created)

**Created**: 2026-12-24

**Status**: Draft

**Input**: User description: "Ship a default store that keeps jobs and nodes in a relational database, so that existing Travako users keep using their database, and ship the contract test suite that any other store must pass. Technical source: `docs/design/v4-design.md`, sections 6 and 9."

## User Scenarios & Testing *(mandatory)*

The people served are **operators** and **application developers** who run the scheduler against a relational database,
and **store implementers** who write another store and need a way to prove it correct. This feature builds on the
store contract defined in spec 001.

### User Story 1 - Run the scheduler on my existing database (Priority: P1)

An operator points the scheduler at the application's relational database and jobs are kept there, with the same
behaviour as the in-memory store. No separate server or extra infrastructure is needed.

**Why this priority**: It makes the scheduler usable in production, and it is the default for every user.

**Independent Test**: Run the full contract suite against the database store on each supported database, and run a
three-node scheduling test against the same database.

**Acceptance Scenarios**:

1. **Given** a supported database with the scheduler tables present, **When** the scheduler starts, **Then** jobs
   can be created, run and completed with the same results as with the in-memory store.
2. **Given** several nodes connected to the same database, **When** one due job is looked for by all of them at the
   same moment, **Then** exactly one node receives it.
3. **Given** a node whose own clock is minutes wrong, **When** jobs become due, **Then** due times and expiry are
   decided by the database's clock, and nothing runs early or late because of the node's clock.
4. **Given** the application uses a table-name prefix, **When** the scheduler runs, **Then** it uses only prefixed
   tables.

---

### User Story 2 - Check that every store is correct (Priority: P1)

A store implementer runs one shared contract suite against a store and gets a pass or a clear failure per rule: atomic
claiming, ownership checks on completion, no overlap, correct wake-up hints, safe repeats of recovery, and so on. The
same suite runs against the in-memory store and the database store.

**Why this priority**: The scheduler's guarantees only hold if every store obeys the contract, so the contract needs a
proof that anyone can run.

**Independent Test**: Run the suite against the in-memory store, the database store, and a store with a deliberately
introduced fault (for example a claim that can be won twice), and check that the fault is caught.

**Acceptance Scenarios**:

1. **Given** a correct store, **When** the suite runs, **Then** all tests pass.
2. **Given** a store where two callers can both receive the same job, **When** the multi-threaded claim test runs,
   **Then** the suite fails and says which rule was broken.
3. **Given** a store that only implements some groups of operations, **When** the suite for those groups runs, **Then**
   only those groups are tested.
4. **Given** the suite, **When** a third party depends on it, **Then** they can run it against their own store
   without copying code.

---

### User Story 3 - Control the schema (Priority: P2)

An operator controls how the scheduler's tables come to exist. By default the scheduler never changes the database
structure itself. It can check at startup that the tables are present and complete, and fail early with a clear
message if they are not. For tests and prototypes it can create the tables.

**Why this priority**: Production databases are owned by migration tooling; silent schema changes are unacceptable,
while a clear early failure saves hours.

**Independent Test**: Start the scheduler against an empty database in each mode ("none", "validate", "create") and
check the outcome.

**Acceptance Scenarios**:

1. **Given** the default setting, **When** the scheduler starts, **Then** it does not change the database structure.
2. **Given** the validate setting and a missing column, **When** the scheduler starts, **Then** it fails at startup
   with a message that names the missing table or column.
3. **Given** the create setting and an empty test database, **When** the scheduler starts, **Then** the tables are
   created and jobs run.

---

### User Story 4 - Faster claiming where the database allows it (Priority: P3)

An operator on a database that supports skipping locked rows can switch to an optional faster way of claiming jobs.
The portable way remains the default and behaves identically.

**Why this priority**: A performance option, useful under heavy contention only.

**Independent Test**: Run the contract suite and the race test with the option on, on a database that supports it.

**Acceptance Scenarios**:

1. **Given** the option enabled on a supporting database, **When** the contract suite runs, **Then** all tests pass.
2. **Given** the option enabled on a database that does not support it, **When** the scheduler starts, **Then** it
   fails at startup with a clear message (or falls back, as documented).

---

### Edge Cases

- The database connection drops in the middle of a claim: the job is either fully claimed or untouched, never half.
- Two nodes complete the same job at once (a stale owner and the new owner): only the current owner's result applies.
- A stored schedule or parameter text is damaged: reading it reports a clear error for that job and does not stop the
  scheduler from running other jobs.
- A very large number of parameters or long parameter values: stored and returned unchanged, within a documented size
  limit.
- A table prefix with unusual characters: rejected at startup with a clear message.
- The database's time zone setting differs from the application's: times are still correct.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST provide a store that keeps jobs and node records in a relational database and implements
  every operation of the store contract from spec 001.
- **FR-002**: Each store operation MUST be atomic on its own, and the store MUST NOT require a transaction that spans a
  job's run.
- **FR-003**: Claiming MUST ensure that for one due job at most one caller wins, across any number of nodes.
- **FR-004**: Completing a run MUST apply only if the caller is still the owner with the matching token, and MUST
  report otherwise.
- **FR-005**: The store MUST use the database's own clock for all due-time and expiry decisions.
- **FR-006**: The store MUST work on PostgreSQL, MySQL and Oracle (all in the automated test matrix) and on H2 (fast
  tests), and is expected to work on MariaDB and SQL Server without database-specific code.
- **FR-007**: The store MUST keep all of a job's state in one record, with its parameters stored with it, and MUST
  keep a second record per node for observation.
- **FR-008**: The store MUST support an optional table-name prefix, applied consistently.
- **FR-009**: The store MUST offer three schema modes: none (default, changes nothing), validate (fails early with a
  clear message when tables or columns are missing), and create (for tests and prototypes only).
- **FR-010**: The store MUST offer an optional faster claim strategy on databases that support it, with identical
  behaviour to the default.
- **FR-011**: The system MUST provide a contract suite that checks every rule of the store contract, split by
  operation group, runnable against any store without copying code.
- **FR-012**: The contract suite MUST include a multi-threaded test that tries to claim the same jobs from many
  callers and many store instances, and fails if any job is claimed twice.
- **FR-013**: The suite and the database store MUST be run in the build against the supported databases (nightly for
  the slower ones).
- **FR-014**: The store MUST add no framework dependency beyond the persistence library it is built on, and MUST NOT
  depend on the scheduler engine.

### Key Entities

- **Job record**: The stored form of a job: key, cluster, handler, schedule, state, due time, owner, ownership expiry,
  token, attempt, policies, parameters, last error.
- **Node record**: The stored form of a node: identifier, host, state, start time, last keep-alive, library version.
- **Contract rule**: One statement a store must satisfy, with a test in the suite.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of contract tests pass on H2, PostgreSQL, MySQL and Oracle for the database store.
- **SC-002**: In the race test with 8 callers and 1,000 due jobs, every job is claimed exactly once, in 100 repeated
  runs.
- **SC-003**: A deliberately faulty store is rejected by the suite in 100% of the seeded-fault cases.
- **SC-004**: With a node clock set 10 minutes off, no job runs earlier or later than the same job with a correct
  clock.
- **SC-005**: Starting with the validate setting against a database missing one column reports the missing column by
  name in 100% of cases.
- **SC-006**: A store implementer can run the contract suite against a new store by adding one dependency and one test
  class.

## Assumptions

- The store contract is the one defined in spec 001; this feature adds no new store operations.
- The shipped baseline table scripts and the v3 migration are delivered in spec 004; until then, tests use the create
  schema mode.
- The choice of persistence library is made in the plan, not here; the existing v3 library is the default candidate.
- MariaDB and SQL Server are expected to work but are not in the automated test matrix.
- Parameter values and error messages have documented size limits (parameters as text, error text trimmed).
