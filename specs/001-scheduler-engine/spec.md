# Feature Specification: Scheduler Engine

**Feature Branch**: `001-scheduler-engine` (spec directory name; no git branch has been created)

**Created**: 2026-12-24

**Status**: Draft

**Input**: User description: "Redesign Travako v4 as a light, simple clustered job scheduler: define jobs with cron, fixed-rate, fixed-delay or one-time schedules; run each job on one node at a time across a cluster with no leader; recover jobs when a node dies; add, change and remove jobs and job handlers while the application runs; let teams plug in their own store; keep the code base small and structured, with the rules enforced by the build. Technical source: `docs/design/v4-design.md`."

## User Scenarios & Testing *(mandatory)*

The people served are **application developers** who embed the scheduler, **operators** who run several copies of an
application, and **store implementers** who connect the scheduler to a different storage technology. A "node" is one
running copy of an application. A "cluster" is the set of nodes that share the same jobs.

### User Story 1 - Define and run scheduled jobs (Priority: P1)

A developer describes a job (a name, the work to run, a schedule and optional parameters) and the scheduler runs it at
the right times. Four kinds of schedule are supported: a calendar-style (cron) expression in a chosen time zone, a
fixed rate, a fixed delay after the previous run finishes, and a single run at a given moment.

**Why this priority**: Without this nothing else has value. It is the smallest useful slice of the library.

**Independent Test**: Create a cluster of one node with an in-memory store, define one job of each schedule kind, advance
a controllable clock, and check that each job ran at the expected moments with its parameters.

**Acceptance Scenarios**:

1. **Given** a job with a cron schedule in a named time zone, **When** time passes through several due moments,
   **Then** the job runs at each due moment in that zone, including across a daylight-saving change.
2. **Given** a fixed-rate job and a fixed-delay job with the same period, **When** each run takes longer than usual,
   **Then** the fixed-rate job does not pile up runs and the fixed-delay job always waits the full delay after a run
   ends.
3. **Given** a one-time job, **When** its moment arrives and the run succeeds, **Then** it runs once and is then
   marked done.
4. **Given** a job with parameters, **When** it runs, **Then** it receives those parameters, the moment it was
   scheduled for, and the attempt number.
5. **Given** an invalid definition (for example no schedule, or a malformed cron expression), **When** the developer
   tries to create the job, **Then** it is rejected immediately with a message that names the problem.

---

### User Story 2 - Exactly one node runs each job at a time (Priority: P1)

An operator runs several nodes of the same application. For every due moment of a job, one node runs it, and the same
job never runs twice at once, however many nodes there are. No node has a special role, and nodes can join or leave at
any time without reconfiguration.

**Why this priority**: This is the reason the library exists; running a job twice (or never) is the failure users
fear most.

**Independent Test**: Start three nodes against one store with a hundred jobs, run for a fixed period with a
controllable clock, and count runs per due moment: every due moment has exactly one run and no two runs of a job
overlap.

**Acceptance Scenarios**:

1. **Given** three nodes and a job that is due, **When** all nodes look for work at the same moment, **Then** exactly
   one node runs the job.
2. **Given** a job whose run is still in progress when its next due moment arrives, **When** the moment passes,
   **Then** no second run starts until the first has finished.
3. **Given** a running cluster, **When** a new node starts, **Then** it begins sharing the work without any change to
   the other nodes.
4. **Given** a cluster where some nodes do not know about a particular job's work, **When** that job is due, **Then**
   only a node that knows how to run it picks it up.

---

### User Story 3 - Recover from node failure and shut down cleanly (Priority: P1)

When a node crashes in the middle of a job, another node runs that job again without human action. When a node is
stopped normally, it finishes or hands back its work so that nothing waits for a timeout.

**Why this priority**: A scheduler that stops working when a machine dies is not usable in production.

**Independent Test**: Start two nodes, stop one abruptly while it is running a job, and check that the other node
runs the job within the documented recovery time. Repeat with a normal shutdown and check for immediate hand-over.

**Acceptance Scenarios**:

1. **Given** a node that is running a job, **When** the node crashes, **Then** another node runs that job within the
   documented recovery time (40 seconds with default settings).
2. **Given** a node that is stopped normally, **When** shutdown starts, **Then** it stops taking new work, waits up to
   a configurable time for running jobs, tells the running jobs to stop, and hands any unfinished job back so another
   node picks it up at once.
3. **Given** a node that lost its connection to the store for longer than the recovery time, **When** the connection
   returns, **Then** its old result for a job that another node has since taken over is discarded, and the job is not
   marked done twice.
4. **Given** a job that may run again after a failure, **When** it runs, **Then** it can read a stable identifier for
   this due moment, so that it can avoid repeating side effects.

---

### User Story 4 - Add, change and remove jobs and handlers while running (Priority: P2)

A developer adds, changes and removes jobs while the application is running, without restarting any node. Today (v3)
this is done through a registry; it must remain possible. A developer can also add a new kind of job (a "handler") to a
running node.

**Why this priority**: Applications create jobs from user actions (for example "send a reminder in an hour"), so
runtime management is part of the existing contract.

**Independent Test**: With two running nodes, create a job on the first, and check that either node runs it at its due
time without any restart; then change, pause, resume, trigger and delete it.

**Acceptance Scenarios**:

1. **Given** a running cluster, **When** a developer creates a new job for an existing handler on one node, **Then**
   it is run by the cluster at its due moment, no later than the normal look-for-work interval after that moment.
2. **Given** a job key that already exists, **When** a developer creates a job with that key, **Then** the job is
   updated; and **When** the developer asks to create it only if absent, **Then** the existing job is left untouched
   and the developer is told it already existed.
3. **Given** an existing job, **When** the developer changes its schedule or parameters, **Then** the next run uses
   the new values and a run in progress is not interrupted.
4. **Given** an existing job, **When** the developer pauses, resumes, triggers it now, or deletes it, **Then** the
   job behaves accordingly, and pausing or deleting a job that is running takes effect when that run ends.
5. **Given** a running node, **When** a developer registers a new handler (by name, or by job class), **Then** the
   node can run jobs for it from the next look-for-work cycle, with no restart.
6. **Given** a job that names a job class, **When** a node that does not know that class claims it, **Then** the node
   hands it back, avoids it for a short time, and another node that knows the class runs it. Classes are created only
   from an allow-list, never from arbitrary names stored in the data.

---

### User Story 5 - Handle failures, retries, lateness and timeouts (Priority: P2)

A developer controls what happens when a job fails, runs too long, or could not run on time (for example after all
nodes were down).

**Why this priority**: Real jobs fail and real systems have downtime; the behaviour must be predictable.

**Independent Test**: Make a job fail, hang and be late in turn, and check the retry delays, the timeout, and the
lateness rule against the documented values.

**Acceptance Scenarios**:

1. **Given** a job with a maximum number of attempts, **When** a run fails, **Then** it is retried after an increasing
   delay until it succeeds or the attempts run out.
2. **Given** a recurring job whose attempts ran out, **When** the failure is final, **Then** the job moves on to its
   next regular due moment and the failure is reported; **Given** a one-time job, **Then** it ends in a failed state.
3. **Given** a job with a timeout, **When** a run exceeds it, **Then** the run is told to stop and counts as failed.
4. **Given** a job that missed its due moment by more than the lateness threshold, **When** the job's lateness policy is
   "run now", **Then** it runs once (missed moments are not replayed); **When** the policy is "skip", **Then** it does
   not run for the missed moment and waits for the next one.

---

### User Story 6 - Plug in a different store (Priority: P2)

A store implementer connects the scheduler to another storage technology by implementing a small, documented set of
operations, and proves it correct with a shared contract test suite. An in-memory store is included for tests.

**Why this priority**: The storage choice must belong to the user; the default store (a separate feature) is just
one implementation.

**Independent Test**: Run the contract suite against the in-memory store and against a deliberately broken store, and
check that the first passes and the second fails with a clear message.

**Acceptance Scenarios**:

1. **Given** a store that implements the documented operations, **When** the contract suite runs against it, **Then**
   it reports exactly which rule fails, if any.
2. **Given** the scheduler configured with a custom store, **When** jobs are scheduled and run, **Then** behaviour is
   the same as with the in-memory store.
3. **Given** a store that implements only some of the operation groups, **When** the developer assembles a complete
   store from separate parts, **Then** the scheduler accepts it.

---

### User Story 7 - Observe what the scheduler is doing (Priority: P3)

An operator or developer can see when jobs are picked up, started, succeeded, failed, skipped, handed back, or lost
to another node, and can see jobs that no running node is able to run.

**Why this priority**: Needed to run it in production, but the scheduler works without it.

**Independent Test**: Register a listener, run a mix of successful and failing jobs, and check the events received.

**Acceptance Scenarios**:

1. **Given** a registered listener, **When** a job runs, **Then** the listener receives the start and the outcome
   (success, failure with the error, or skipped).
2. **Given** a listener that throws an error, **When** events are delivered, **Then** scheduling is not affected.
3. **Given** a job whose handler no node knows, **When** the cluster looks for work, **Then** that job is reported as
   having no live handler.

---

### User Story 8 - Keep the code base simple, enforced by the build (Priority: P3)

A maintainer needs the code base to stay small and structured as it grows: small single-purpose classes, a fixed
module and package layout, and no forbidden dependencies. The build fails when a rule is broken.

**Why this priority**: It protects every later change, but it delivers no runtime behaviour by itself.

**Independent Test**: Add a deliberately oversized class, a class with a forbidden name, and a forbidden import to a
scratch branch, and check that the build fails for each.

**Acceptance Scenarios**:

1. **Given** a class over the size limit, **When** the build runs, **Then** it fails and names the class.
2. **Given** a module that imports a framework it must not use, **When** the build runs, **Then** it fails.
3. **Given** a package dependency cycle, **When** the build runs, **Then** it fails.

---

### Edge Cases

- The clocks of the nodes disagree by minutes: due moments and ownership timing must not be affected.
- The shared store is unavailable for a while: running jobs continue, and the scheduler resumes by itself.
- A job runs longer than the ownership window: it keeps ownership while its node is alive.
- Two nodes start with the same node identifier: the second is rejected with a clear error unless it is a restart of
  the first.
- A very large backlog of due jobs: work is spread over the free workers and the other nodes, and the node never takes
  more work than it has room for.
- A job is deleted or changed while it is running: the run finishes, and the result of a deleted job is dropped.
- A one-time job is scheduled in the past: it runs as soon as possible.
- No node knows a job's handler: the job stays waiting and is reported, and nothing fails.
- A job key is created twice at the same moment on two nodes: one definition results, with no error.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The system MUST let a developer define a job with a unique key, a handler name, a schedule, optional
  parameters, a lateness policy, a maximum number of attempts with a retry delay, and an optional timeout.
- **FR-002**: The system MUST support cron, fixed-rate, fixed-delay and one-time schedules, with a time zone for cron,
  and MUST store times in a zone-independent form.
- **FR-003**: The system MUST reject an invalid job definition at creation time with a message that names the problem.
- **FR-004**: For each due moment, the system MUST run the job on exactly one node of the cluster, and MUST NOT run
  two instances of the same job at once.
- **FR-005**: The system MUST NOT depend on a leader node, on assigning jobs to nodes, or on messages between nodes;
  every node MUST be able to do every part of the work.
- **FR-006**: A node MUST claim only jobs whose handler it can run, and MUST claim no more work than it has free
  worker capacity for.
- **FR-007**: The system MUST decide ownership and due times using the store's clock, not the clock of any node.
- **FR-008**: The system MUST give a running job an ownership window that is renewed while its node is alive, and
  MUST make a job available again when the window expires after a node failure.
- **FR-009**: The system MUST ignore the result of a node that no longer owns a job.
- **FR-010**: The system MUST deliver each due moment at least once, and MUST give each run a stable identifier for
  its due moment and an increasing ownership token, so that jobs can avoid repeating side effects.
- **FR-011**: On normal shutdown the system MUST stop taking work, wait up to a configurable time for running jobs,
  signal the rest to stop, and hand back unfinished jobs and mark the node down in one step.
- **FR-012**: A developer MUST be able to create, update, create-if-absent, reschedule, change parameters of, pause,
  resume, trigger now, delete, read and list jobs while the application runs, with every node seeing the change within
  the normal look-for-work interval.
- **FR-013**: A developer MUST be able to register and unregister handlers on a running node, by name and by job class;
  unregistering MUST NOT interrupt running jobs.
- **FR-014**: Job classes named in stored data MUST be created only from an allow-list, MUST be accepted only if they
  are job types, and a node that cannot create one MUST hand the job back and avoid it for a short, configurable time.
- **FR-015**: The system MUST retry a failed run up to the configured maximum, with increasing delay, and MUST apply the
  documented final-failure rules for recurring and one-time jobs.
- **FR-016**: The system MUST stop a run that exceeds its timeout and treat it as a failure.
- **FR-017**: The system MUST apply each job's lateness policy ("run now" or "skip") to runs that start later than the
  lateness threshold, without replaying missed moments.
- **FR-018**: The system MUST define its storage needs as a small set of documented operations, each atomic on its own,
  and MUST work with any store that passes the shared contract suite.
- **FR-019**: The system MUST include an in-memory store and a controllable clock for tests, and the contract suite for
  stores.
- **FR-020**: The system MUST report scheduling events (claimed, started, succeeded, failed, skipped, ownership lost,
  handler missing, store error) to registered listeners, and a failing listener MUST NOT affect scheduling.
- **FR-021**: The system MUST keep the periodic work of an idle node to three activities: looking for due work, keeping
  its own jobs and its node record alive, and housekeeping.
- **FR-022**: The system MUST NOT depend on any application framework or on any database technology in its engine, job
  contract or store contract.
- **FR-023**: The build MUST fail when a class, function, parameter list, complexity, naming, package-dependency or
  module-dependency rule from the project constitution is broken.

### Key Entities

- **Job**: A named, scheduled piece of work in a cluster; has a key, a handler, a schedule, parameters, policies, a
  state (waiting, running, paused, done, failed), the next due moment, and the last run.
- **Schedule**: When a job is due: cron with a zone, fixed rate, fixed delay, or once.
- **Handler**: The named code that runs a job on a node; a node can run a job only if it has the handler.
- **Node (runner)**: One running copy of the application, with an identifier, that looks for and runs work.
- **Claim**: A node's temporary ownership of one due job, with an expiry and an increasing token.
- **Outcome**: How a run ended: succeeded, failed (with or without retry), skipped, or handed back.
- **Store**: The shared place where jobs and nodes are recorded, reached only through the documented operations.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A developer can define and run a scheduled job in an in-memory setup in under 15 lines of code, following
  the quick start only.
- **SC-002**: In a three-node test with 100 jobs over one simulated hour, 100% of due moments are run exactly once and
  0 runs of the same job overlap, when no node fails.
- **SC-003**: After a node is killed, every job it was running starts again on another node within 40 seconds with
  default settings, and within 5 seconds of a normal shutdown.
- **SC-004**: A job created at runtime on one node runs on the cluster no later than 10 seconds after its due moment
  with default settings.
- **SC-005**: An idle node makes at most 25 requests per minute to the store with default settings, and the request
  count per job run across the whole cluster does not grow with the number of nodes.
- **SC-006**: The in-memory store and every shipped store pass 100% of the contract suite, and a deliberately broken
  store fails it.
- **SC-007**: The build rejects 100% of the deliberate rule violations listed in User Story 8.
- **SC-008**: The job contract, engine and store contract run in a plain application with no application framework on
  the classpath.

## Assumptions

- This feature covers the job contract, the store contract, the engine, the in-memory store and the contract suite. The
  default database store, the Spring Boot starter and the migration of v3 data are separate features (specs 002 to
  004).
- Delivery is at-least-once. Exactly-once delivery, workflows and dependencies between jobs, sub-second precision, and a
  management user interface are out of scope.
- Cron uses the same six-field format as v3 (seconds first) with numbers, ranges, lists, steps, names and a "no specific value" marker;
  the extended day-of-month and weekday forms and `@daily`-style macros are out of scope for 4.0.
- Parameters are text key-value pairs, as in v3.
- Default timings (look-for-work at most every 5 seconds, node keep-alive every 10 seconds, ownership window 30
  seconds, shutdown wait 30 seconds, lateness threshold 30 seconds) come from `docs/design/v4-design.md` and may be
  tuned after measurement.
- The project constitution (`.specify/memory/constitution.md`) defines the structure rules enforced by the build; the
  numeric limits in it are defaults.
