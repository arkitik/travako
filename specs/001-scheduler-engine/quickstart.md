# Quickstart: validating the Scheduler Engine

**Feature**: [spec.md](./spec.md) | **Contracts**: [contracts/](./contracts/) | **Data model**: [data-model.md](./data-model.md)

A validation guide, not an implementation guide. Every step names the command and the expected result.

## Prerequisites

- JDK 21 and Maven 3.9 or later (`java -version`, `mvn -v`).
- No database and no network: all tests of this feature use the in-memory store and a controllable clock.

## 1. Build rules are active (User Story 8, SC-007)

```bash
mvn -q verify
```

Expected: success on a clean tree. Then, on a scratch change (revert afterwards), add each of these and run
`mvn -q verify` again; each MUST fail and name the offender:

1. a class of more than 150 lines (detekt `LargeClass`);
2. a class named `FooManager` (detekt `ClassNaming`);
3. `import org.springframework.stereotype.Component` in `travako-engine` (Enforcer or ArchUnit);
4. a package cycle between `engine.loop` and `engine.run` (ArchUnit).

## 2. The store contract holds (User Story 6, SC-006)

```bash
mvn -q -pl travako-core/travako-core-tck -am test
```

Expected: `InMemoryStoreContractTest` runs about 60 contract tests, including the 8-thread claim race, all green. The
fault-injection test (a store whose claim can be won twice) is expected to make `ClaimRaceContract` fail.

## 3. One node, all four schedule kinds (User Story 1)

```bash
mvn -q -pl travako-engine test -Dtest='*NextFire*,*Cron*,JobRunnerTest'
```

Expected: cron (including a daylight-saving gap and overlap), fixed-rate without catch-up burst, fixed-delay after
completion, and one-time jobs produce the expected instants; invalid specs fail with a message naming the field.

## 4. Three nodes, no duplicates (User Story 2, SC-002)

```bash
mvn -q -pl travako-engine test -Dtest=MultiEngineTest
```

Expected: 3 engines on one `InMemoryStore`, 100 jobs, one simulated hour: every due moment runs exactly once, no two runs
of a job overlap.

## 5. Crash and graceful shutdown (User Story 3, SC-003)

Same test class, scenarios `killedNodeIsRecoveredWithin40Seconds` and `gracefulCloseHandsBackImmediately`.
Expected: after the simulated crash, the job runs on another engine no later than 40 simulated seconds; after `close()`,
no later than 5 simulated seconds; a stale owner's late `complete` is discarded.

## 6. Runtime registration (User Story 4, SC-004)

```bash
mvn -q -pl travako-engine test -Dtest=RuntimeRegistrationTest
```

Expected: a job created on engine A runs on A or B within the poll interval; `scheduleIfAbsent` leaves an existing job
untouched; `registerHandler` takes effect on the next poll; a class handler unknown to one engine is released and run by
the other; a class outside the allow-list is never instantiated.

## 7. Failure handling and observability (User Stories 5 and 7)

```bash
mvn -q -pl travako-engine test -Dtest='RetryTest,MisfireTest,TimeoutTest,ListenerTest'
```

Expected: retry delays equal `backoff * attempt`; a final failure moves a recurring job to its next fire and ends a
one-time job as `FAILED`; a late claim follows its `Misfire` policy; a timeout cancels the run; a throwing listener does
not affect scheduling; a job without a live handler is reported.

## 8. Idle request budget (SC-005)

Test `IdleLoadTest` counts store calls on a counting wrapper around `InMemoryStore` over simulated minutes with no jobs
due. Expected: at most 25 calls per minute per node with default settings.

## 9. Java and framework-free (SC-001, SC-008)

```bash
mvn -q -pl travako-engine dependency:tree
mvn -q -pl travako-engine test -Dtest=JavaSmokeTest
```

Expected: the dependency tree shows only the protocol, core-store, kotlin-stdlib and slf4j-api; the Java test builds an
engine, schedules a job and sees it run. The minimal example of contract `engine-builder.md` fits in under 15 lines.
