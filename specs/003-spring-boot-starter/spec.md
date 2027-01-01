# Feature Specification: Spring Boot Starter

**Feature Branch**: `003-spring-boot-starter` (spec directory name; no git branch has been created)

**Created**: 2026-12-24

**Status**: Draft

**Input**: User description: "A thin Spring Boot starter so that adding one dependency and one setting gives a running Travako scheduler: Job beans become handlers, JobSpec beans become scheduled jobs, the default database store uses the application's data source, with metrics and a sample application. No annotations are used. Technical source: `docs/design/v4-design.md`, sections 5.6 and 10."

## User Scenarios & Testing *(mandatory)*

The people served are **Spring Boot application developers** who want the scheduler working with minimal setup, and
**operators** who tune it through the application's configuration. This feature builds on specs 001 and 002.

### User Story 1 - One dependency and one setting (Priority: P1)

A developer adds the starter and sets the cluster name. The scheduler starts with the application, uses the
application's existing database connection for its store, and stops gracefully when the application stops.

**Why this priority**: This is the whole point of a starter, and the way nearly all users will adopt the library.

**Independent Test**: Start a minimal application with the starter, one database and the cluster setting, and check
that the scheduler runs and stops with the application.

**Acceptance Scenarios**:

1. **Given** an application with the starter and a data source, **When** it starts with only the cluster name set,
   **Then** the scheduler runs with the default store and default settings.
2. **Given** the application is stopped, **When** shutdown begins, **Then** the scheduler stops taking work, waits for
   running jobs up to the configured time, hands back unfinished jobs, and stops.
3. **Given** the cluster name is missing, **When** the application starts, **Then** it fails with a message that names
   the missing setting.

---

### User Story 2 - Declare jobs with plain beans (Priority: P1)

A developer writes a job as an ordinary bean that implements the job contract, and declares when it runs with a plain
job-description bean. No annotation and no annotation processing is involved. Every job bean becomes a handler, and
every job-description bean is created as a scheduled job at startup.

**Why this priority**: It replaces the v3 bean-based job declaration, which most existing applications use.

**Independent Test**: Start an application with one job bean and one job-description bean, and check that the job runs
on its schedule.

**Acceptance Scenarios**:

1. **Given** a bean that implements the job contract, **When** the application starts, **Then** it is available as a
   handler by its bean name and by its class name.
2. **Given** a job-description bean, **When** the application starts, **Then** the job exists and runs at its
   schedule.
3. **Given** the "declared wins" sync mode, **When** a node starts with a changed schedule, **Then** the stored
   schedule is updated but the paused state and runtime parameters are kept; **Given** "create only", **Then** an
   existing job is never touched; **Given** "off", **Then** no job is created at startup.
4. **Given** a job created at runtime through the scheduler, **When** the application restarts, **Then** it is still
   there and still runs.

---

### User Story 3 - Configure and tune through settings (Priority: P2)

An operator tunes the scheduler with application settings that have safe defaults and early validation: worker count,
look-for-work interval, keep-alive interval, ownership window, shutdown wait, lateness threshold, housekeeping, the
default store options, and class-handler options.

**Why this priority**: Operators need control without code changes, and bad values must fail at startup, not at
runtime.

**Independent Test**: Start with valid and invalid settings, and check defaults, overrides and error messages.

**Acceptance Scenarios**:

1. **Given** no settings other than the cluster name, **When** the application starts, **Then** every other setting
   has its documented default.
2. **Given** an ownership window shorter than three keep-alive intervals, **When** the application starts, **Then** it
   fails with a message that explains the rule.
3. **Given** a custom store provided as a bean, **When** the application starts, **Then** the default database store
   is not created and the custom store is used.

---

### User Story 4 - See metrics (Priority: P3)

When the application has a metrics library, the starter publishes scheduler metrics (run counts and durations by
outcome, late runs, lost ownership, busy and queued workers, store errors, jobs without a live handler) with no extra
configuration.

**Why this priority**: Operations value, but not needed for the scheduler to work.

**Independent Test**: Start with and without the metrics library on the classpath and check the metrics and the
absence of errors.

**Acceptance Scenarios**:

1. **Given** the metrics library is present, **When** jobs run, **Then** the documented metrics are published.
2. **Given** the metrics library is absent, **When** the application starts, **Then** it starts normally.

---

### User Story 5 - A sample application (Priority: P3)

A developer can run a sample application with three instances and watch jobs being shared, a node being stopped, and
its jobs being taken over.

**Why this priority**: It replaces the manual test application of v3 and serves as living documentation.

**Independent Test**: Start three instances of the sample against one database and follow the steps in its guide.

**Acceptance Scenarios**:

1. **Given** the three running instances, **When** one is stopped abruptly, **Then** the guide's expected take-over
   happens within the documented time.

---

### Edge Cases

- An application that already defines its own scheduling thread pool: the scheduler does not borrow it and its own
  settings always apply.
- Two job beans with the same bean name or handler name: startup fails with a message that names both.
- A job-description bean that refers to a handler no bean provides: the job is created and reported as having no live
  handler, and the application still starts.
- A job bean that is not a singleton: documented as unsupported, with a startup message.
- An application with several data sources: the setting that selects the data source for the store is documented and
  tested.
- A class handler in stored data whose class is a bean: it runs; a class that is not a bean and not on the allow-list:
  handed back and reported.

## Requirements *(mandatory)*

### Functional Requirements

- **FR-001**: The starter MUST start the scheduler when the application context is ready, and stop it gracefully when
  the application stops.
- **FR-002**: The starter MUST require the cluster name, and MUST fail at startup with a clear message when it is
  missing or any setting is invalid.
- **FR-003**: The starter MUST provide the default database store using the application's data source (or a
  dedicated data source from settings), and MUST NOT create it when the application provides its own store bean.
- **FR-004**: The starter MUST register every job bean as a handler under its bean name and its class name.
- **FR-005**: The starter MUST create every job-description bean as a job at startup, according to the sync mode
  ("declared wins" by default, "create only", "off").
- **FR-006**: The starter MUST NOT define or require any annotation, and MUST NOT use annotation processing.
- **FR-007**: The starter MUST resolve class handlers to existing beans, and create other classes only when their
  package is on the configured allow-list.
- **FR-008**: The starter MUST expose the scheduler facade as a bean so that application code can manage jobs and
  handlers at runtime.
- **FR-009**: The starter MUST bind all settings under one documented prefix with documented defaults, and MUST
  validate the ownership-window rule.
- **FR-010**: The starter MUST publish the documented metrics when a metrics library is present, and MUST work
  without it.
- **FR-011**: The starter MUST contain only wiring: no scheduling logic, no store logic.
- **FR-012**: The project MUST include a sample application and a guide for running three instances.
- **FR-013**: The starter MUST detect duplicate handler names at startup and fail with a message that names them. Beans that share a
  class are not duplicates: they are handlers by bean name only, and a warning names them (changed 2027-01-01).

### Key Entities

- **Settings**: The documented configuration of the scheduler, with defaults and validation.
- **Job bean**: An application component that implements the job contract.
- **Job-description bean**: An application component that describes one scheduled job.
- **Sync mode**: How startup job descriptions are applied to stored jobs.

## Success Criteria *(mandatory)*

### Measurable Outcomes

- **SC-001**: A developer gets a working scheduler with one dependency and one setting, in under 5 minutes, using
  only the quick start.
- **SC-002**: 100% of invalid setting combinations covered by the test suite fail at startup, each with a message that
  names the setting.
- **SC-003**: In the three-instance sample, stopping an instance abruptly results in its jobs running elsewhere within
  40 seconds with default settings.
- **SC-004**: The starter contains no scheduling or store logic, checked by the build's dependency and class rules.
- **SC-005**: The application starts normally in 100% of the test cases with and without the metrics library.

## Assumptions

- The starter targets the Spring Boot version used by the project at the time of implementation (Spring Boot 4 line,
  as in v3).
- Spring is named here because the integration is the feature; the rest of the scheduler does not depend on it.
- The default store from spec 002 and the engine from spec 001 are available.
- v3 job beans (`JobInstanceBean`) are not supported; migration of code is described in spec 004's guide.
