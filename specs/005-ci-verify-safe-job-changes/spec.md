# Feature Specification: Checked Pull Requests and Safe Job Changes

**Feature Branch**: `005-ci-verify-safe-job-changes`

**Created**: 2026-12-31

**Status**: Draft

**Input**: User description: "Fix code review findings M9, M1 and M2, in that order of priority. M9: CI on pull
requests only compiles; run the full verify (tests, static analysis, architecture rules) on pull requests. M1:
reschedule and updateParams are read-then-write over the whole job spec, so a concurrent cancel is undone or a
concurrent change is lost (and N6: the start-up sync of a declared job overwrites params changed at the same
moment). M2: a pause requested during a run is lost when the job is reclaimed or released, and the
stale flag pauses the job again after a later resume."

## User Scenarios & Testing *(mandatory)*

### User Story 1 - A broken change cannot look mergeable (Priority: P1)

A maintainer opens a pull request. The automatic check runs everything the project requires before a merge: all tests,
including those against real databases, and all build rules. A change that breaks any of them shows as failed.

**Why this priority**: Today only compilation is checked, so a change that breaks the job claim or a store rule merges
green. The other two stories are only protected once this one is in place.

**Independent Test**: Open a pull request that breaks one test, and another that breaks one build rule; both show a
failed check, and an unchanged branch shows a passed one.

**Acceptance Scenarios**:

1. **Given** a pull request with a failing test, **When** the check runs, **Then** it fails and names the test.
2. **Given** a pull request that compiles but breaks a size, naming or dependency rule, **When** the check runs,
   **Then** it fails and names the rule.
3. **Given** a failed check, **When** the maintainer reads its result, **Then** they can tell which test or rule
   failed without running the build themselves.
4. **Given** a pull request from a fork, **When** the check runs, **Then** it completes without any repository secret.

---

### User Story 2 - A job change never undoes another one (Priority: P2)

An application changes a job's schedule or its parameters while other nodes or threads cancel or change the same job.
Each change touches only what it names, and never brings a cancelled job back.

**Why this priority**: The loss is silent. A cancelled job that returns runs work the operator had stopped.

**Independent Test**: Run a schedule change and a cancel, or a schedule change and a parameter change, at the same
time on one job, many times, and check the job's final state.

**Acceptance Scenarios**:

1. **Given** a job, **When** it is cancelled while its schedule is being changed, **Then** the job does not exist
   afterwards, and the schedule change reports either the change made before the cancel or that there is no such job.
2. **Given** a job, **When** it is cancelled while its parameters are being changed, **Then** the job does not exist
   afterwards.
3. **Given** a job, **When** one caller changes its schedule and another its parameters at the same time, **Then** both
   changes are stored.
4. **Given** no job with a key, **When** its schedule or parameters are changed, **Then** nothing is created and the
   caller is told there is no such job.
5. **Given** a job declared in code without parameters, **When** its parameters are changed while a node starts,
   **Then** the changed parameters are kept.

---

### User Story 3 - A pause stays a pause, and a resume stays a resume (Priority: P3)

An operator pauses a job that is running. Whatever then happens to the node running it, the job is paused once that
run is over, unless that run finishes the job, and after a resume it is not paused again by the same request.

**Why this priority**: A paused job that runs anyway is visible to the operator only after the damage. It needs a node
to die or shut down during the run, so it is rarer than story 2.

**Independent Test**: Pause a running job, stop its node (abruptly, and by normal shutdown), and check the job's state;
resume it, let it run, and check it is waiting for its next run.

**Acceptance Scenarios**:

1. **Given** a running job with a pause requested, **When** its node dies and the job is recovered, **Then** the job is
   paused and does not run.
2. **Given** a running job with a pause requested, **When** its node shuts down or restarts and hands the job back,
   **Then** the job is paused.
3. **Given** a job paused in either of these ways, **When** it is resumed and completes its next run, **Then** it waits
   for the following run and is not paused.
4. **Given** a running job that was paused and then resumed before its run ended, **When** the node dies, **Then** the
   job is waiting, not paused.

### Edge Cases

- A schedule change for a running job: the run continues, and the new schedule applies to what follows, as today.
- A schedule or parameter change for a paused job: the job stays paused.
- Two changes to the same property at the same time: the later one wins; neither creates or removes a job.
- A job is cancelled and created again with the same key while a change is under way: the change may apply to the new
  job or report no such job, but must not restore anything from the old one.
- A pause requested during a job's last run: the job ends finished (done or failed), and the request is used up.
- A job interrupted and then paused keeps the fire it did not finish; on resume the misfire policy decides about it, and
  an interrupted run is not dropped by that policy.
- A job stored by an earlier version that is waiting with a forgotten pause request: it is not paused after a resume.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: Every pull request MUST be checked by the complete verification the project requires: compilation, all
  tests the project's default verification runs, static analysis, dependency direction rules and package rules.
- **FR-002**: The check MUST include the tests against the real databases the project supports in its tests; a database
  that cannot be started MUST fail the check, never skip its tests.
- **FR-003**: The check MUST fail if any part fails, and its output MUST name the failing test or rule.
- **FR-004**: The check MUST need no secret and no database prepared by hand.
- **FR-005**: Changing a job's schedule MUST leave its parameters and other settings as they are at the moment of the
  change, and changing its parameters MUST leave its schedule and other settings as they are.
- **FR-006**: Changing a job's schedule or parameters MUST never create a job.
- **FR-007**: A caller MUST be told when there was no job to change.
- **FR-008**: A pause requested during a run MUST take effect when the run ends for any reason: success, failure, time
  limit, lost lease, node shutdown or node restart. A run that finishes the job (no next run, or no retry left) leaves
  it finished, not paused.
- **FR-009**: A pause request MUST be used up once it takes effect or is withdrawn by a resume, and MUST NOT pause the
  job again later.
- **FR-010**: FR-005 to FR-009 MUST hold for every store that passes the shared store contract, and the contract MUST
  test them.
- **FR-011**: The design documentation MUST state the behaviour of FR-005 to FR-009.
- **FR-012**: A start-up sync of a declaration without parameters MUST never change stored parameters. (Built ahead of
  the rest of this feature.)

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: 100% of pull requests show a result of the complete verification before they can be judged mergeable.
- **SC-002**: A deliberately broken test and a deliberately broken build rule each produce a failed check.
- **SC-003**: The check gives its result within 30 minutes of the pull request being updated.
- **SC-004**: In 1,000 trials of a change racing a cancel of the same job, no cancelled job exists afterwards.
- **SC-005**: In 1,000 trials of a schedule change racing a parameter change, no change is lost.
- **SC-006**: In every way a run can end that leaves a further run, a job with a pause requested ends up paused, and
  after one resume it runs again without a second resume.

## Assumptions

- Scope is findings M9, M1 and M2 only. The other findings of the review are not part of this feature.
- Blocking a merge on a failed check is a repository setting that the owner applies; the feature provides the check.
- The check may start the databases it needs on the build machine. It does not use the team's shared test databases.
- The 30-minute limit is a chosen target, not a measurement; how long the full verification takes on the build service
  is not yet known.
- The tests have so far run against shared databases. Starting databases during the check has not been tried yet and
  may need fixes to the tests.
- The check on pushes to branches may stay as it is; this feature concerns pull requests.
- Tests marked as slow (today one large migration test) are not part of the default verification and stay out of the
  check.
- The release workflow (finding M10) is unchanged.
- Delivery stays at least once, and a running job is never stopped by a pause.
