# Research: Scheduler Engine

**Feature**: [spec.md](./spec.md) | **Plan**: [plan.md](./plan.md) | **Design source**: `docs/design/v4-design.md`

The design document already settles the architecture (leaderless claiming, store roles, engine classes). This file
resolves the remaining technical unknowns: the build tooling that enforces the constitution, and a few engine
implementation choices. Facts about tools come from the vendors' pages read on 2026-12-24; anything not confirmed there
is marked **unconfirmed** and is checked by the first tasks (a tooling spike) before code depends on it.

## R1. Running detekt from Maven

- **Decision**: Run `dev.detekt:detekt-cli:2.0.0-alpha.8` (main class `dev.detekt.cli.Main`) through
  `maven-antrun-plugin`, bound to the `verify` phase with `failonerror="true"`, once per module, using the shared
  `config/detekt/detekt.yml`. The CLI exits with code 2 when it finds issues, which fails the build.
- **Rationale**: detekt.dev documents no official Maven plugin; the documented Maven route is the Ant task. The 2.0 line is
  chosen because the project is on Kotlin 2.3.20, and the 1.x line's support for Kotlin 2.x syntax is **unconfirmed**.
- **Alternatives considered**:
  - detekt 1.23.8 (newest 1.x listed): stable, but Kotlin 2.x compatibility and its rule keys (`threshold`,
    `thresholdInClasses`, ...) were not checked. It is the fallback if the 2.0 alpha proves unusable in the spike.
  - A community Maven plugin (`io.gitlab.arturbosch` coordinates): **not checked**; adds an unreviewed dependency.
  - ktlint only: does not measure size or complexity.
- **Spike result (T004, 2026-12-24)**: Confirmed. `detekt-cli:2.0.0-alpha.8` is added as a dependency of
  `maven-antrun-plugin`, and the `java` task runs `dev.detekt.cli.Main` with `maven.plugin.classpath`; it parses this code
  base (Kotlin 2.3.20, JDK 27 runtime) and exits 2 on findings, which fails the build. `validation: true` in the default
  config rejects unknown keys, so every key in `config/detekt/detekt.yml` is known to exist. `LongParameterList` reports
  nothing in the default (light) analysis mode: the run therefore passes `--analysis-mode full` and `--classpath` with the
  module's existing class path entries. The 1.23.8 fallback is not needed.
- **Risk**: 2.0.0-alpha.8 is an alpha. Mitigation: pin the exact version; spike task T-001 confirms that it parses this
  code base and that every rule key below exists (generate the default config with the CLI and diff the keys).

## R2. detekt rule settings that express the constitution

Keys are from the 2.0.0-alpha.8 rule pages (1.x names differ).

| Constitution limit (Principle I)       | Rule                       | Setting                                            |
|----------------------------------------|----------------------------|----------------------------------------------------|
| Class at most 150 lines                | `LargeClass`               | `allowedLines: 150`                                |
| Function at most 20 lines              | `LongMethod`               | `allowedLines: 20`                                 |
| At most 4 parameters                   | `LongParameterList`        | `allowedFunctionParameters: 4`, `allowedConstructorParameters: 4`, `ignoreDataClasses: true` (the data-carrier exemption of constitution 1.0.1) |
| Complexity at most 8                   | `CyclomaticComplexMethod`  | `allowedComplexity: 8`                             |
| Nesting depth at most 3                | `NestedBlockDepth`         | `allowedDepth: 3`                                  |
| At most 10 functions per class         | `TooManyFunctions`         | `allowedFunctionsPerClass: 10` (and per file, interface, object: 10) |
| At most 3 returns per function         | `ReturnCount`              | `max: 3`                                           |
| No `Impl`/`Manager`/`Util`/... names   | `ClassNaming`              | `classPattern` that rejects those suffixes (a negative-lookahead pattern; verified in the spike) |

`LargeClass` and `LongMethod` need type resolution in some versions: **unconfirmed**; the spike checks that the rules run
without it, otherwise the antrun step supplies the compiled classpath.

**Spike result (T004/T008)**: `LargeClass`, `LongMethod`, `TooManyFunctions` and `ClassNaming` run without type
resolution; `LongParameterList` does not (silent without `--analysis-mode full` and a class path). A class of 150 lines
passes and one of 160 fails `LargeClass` (`allowedLines` is the allowed maximum); 11 functions in a class fail
`TooManyFunctions` (`allowed...: 10`); the `ClassNaming` lookahead pattern rejects `FooManager`.

## R3. Forbidden dependencies: Enforcer and ArchUnit, not detekt

- **Decision**: Module-level dependency rules (no Spring, Exposed or radix in protocol, core-store, engine, tck; the
  engine does not depend on a store implementation) are enforced by `maven-enforcer-plugin` 3.7.0 `bannedDependencies`
  (`excludes` with `groupId` entries; transitive search is on by default). Source-level rules (no framework or
  persistence import in the engine, no package cycles, `engine.loop` does not use `engine.run` internals) are enforced
  by ArchUnit tests. detekt's `ForbiddenImport` is **not** used.
- **Rationale**: The detekt pages describe no way to give each module a different `ForbiddenImport` list, and how
  several config files merge is not stated. Enforcer is definitive for what is on the classpath, and ArchUnit checks
  what the compiled code actually uses.
- **Alternatives considered**: One detekt config per module with `ForbiddenImport` (works, but five near-duplicate
  config files); Enforcer only (misses code that uses a class that arrives by another route).
- **Follow-up**: design document section 4.6 lists `ForbiddenImport` under detekt; update it to this split.

## R4. Explicit API mode

- **Decision**: Pass `-Xexplicit-api=strict` to the Kotlin compiler through the `<args>` of `kotlin-maven-plugin` in
  `travako-protocol`, `travako-core-store` and `travako-engine`.
- **Rationale**: The `<args>` element is the documented way to pass compiler flags. That this specific flag works through
  it is **unconfirmed**; the spike compiles a class without a visibility modifier and expects a compile error.
- **Spike result (T003, 2026-12-24)**: Confirmed. With `-Xexplicit-api=strict` in `<args>`, a class without a visibility
  modifier fails the build with "Visibility must be specified in explicit API mode"; with `internal` it compiles. The
  flag also applies to test sources, so it is set on the `compile` execution only (in root `pluginManagement`), and
  `travako-core-tck` overrides the arguments to switch it off (the TCK is a test kit, not public API).
- **Alternatives considered**: A detekt rule for explicit visibility (weaker, runs later); no enforcement (contradicts
  Principle II).

## R5. ArchUnit

- **Decision**: `com.tngtech.archunit:archunit-junit5:1.5.1` (the guide is for 1.5.1; that it is the newest is
  **unconfirmed**), test scope, one small `PackageRulesTest` in `travako-engine`, plus a dependency-rule test in
  `travako-core-store` and `travako-protocol` (no framework classes).
- **Rationale**: ArchUnit reads compiled bytecode, so Kotlin classes are analysed like Java ones (an inference, checked
  in the spike). Cycle check: `slices().matching("io.arkitik.travako.engine.(*)..").should().beFreeOfCycles()`.
- **Alternatives considered**: Maven module boundaries only (cannot see packages inside a module); Konsist (Kotlin-native,
  not evaluated).

## R6. Test stack

- **Decision**: JUnit 5 (already in the root POM: `junit-jupiter-engine`, `junit-jupiter-params`,
  `kotlin-test-junit5`), `slf4j-simple` for test logging, plain `ExecutorService`/`CountDownLatch` for concurrency
  tests. No mocking library: store roles are faked by `InMemoryStore`, time by `MutableClock`, threads by a manual
  scheduler.
- **Rationale**: Principle V wants engine tests without a database and without sleeping; fakes are simpler than mocks and
  also exercise the contract.
- **Alternatives considered**: Mockito (hides contract violations); Awaitility (only needed if real time is used, which
  the design avoids).

## R7. Making the engine testable without real time

- **Decision**: `LoopScheduler` takes a `ScheduledExecutorService`; production passes a 2-thread scheduler, tests pass a
  `ManualScheduler` (test source of `travako-engine`, ~40 lines) that runs queued tasks when the test advances the
  `MutableClock`. Job code runs on `WorkerPool`, which takes an `Executor` (tests pass a direct executor).
- **Rationale**: Spec success criteria (SC-002, SC-003) are about time over simulated hours; they must run in
  milliseconds.
- **Alternatives considered**: Real timers with short intervals (flaky and slow); coroutines test dispatcher (adds a
  dependency the engine does not otherwise have).

## R8. Time source

- **Decision**: All due-time and lease decisions use `StoreClock.now()`. `InMemoryStore` takes a `java.time.Clock`
  (`MutableClock` in tests, `Clock.systemUTC()` otherwise). Periodic timers use scheduler delays, never wall-clock
  comparisons.
- **Rationale**: Matches FR-007 and the constitution (Principle IV); one place decides what "now" is.
- **Alternatives considered**: An engine-level `Clock` (two sources of time in one system, the v3 clock-skew problem).

## R9. Cron parser

- **Decision**: Implement a small parser in `engine.schedule` for the six-field format (seconds first) with numbers,
  ranges, lists, steps, month and weekday names and `?`; evaluate in the schedule's `ZoneId` and return the next instant.
  Not supported in 4.0: `L`, `W`, `#`, `@daily`-style macros (spec Assumptions).
- **Rationale**: Keeps the engine's dependencies to the standard library and SLF4J (constitution constraint). About 4
  classes of at most 150 lines each (`CronParser`, `CronField`, `CronExpression`, `CronNextFire`).
- **Alternatives considered**: `cron-utils` (a dependency with its own transitive set); Spring's `CronExpression`
  (violates framework-free).
- **Validation**: A table-driven test compares results with fixed expected instants, including a daylight-saving gap and
  overlap and month ends.

## R10. Atomicity in the in-memory store

- **Decision**: `InMemoryState` holds the maps behind one `ReentrantLock`; every role method takes the lock, does its
  work and releases it, so each operation is atomic like the SQL statements of the design.
- **Rationale**: Simple and obviously correct; the concurrency contract test (`ClaimRaceContract`) exercises it with many
  threads.
- **Alternatives considered**: Concurrent maps with compare-and-set per row (faster, harder to reason about); no locking
  (breaks the race test).

## R11. Handler lookup and class handlers

- **Decision**: `HandlerRegistry` is a `ConcurrentHashMap<String, Job>`; `JobResolver` checks it, then, for names
  starting with `class:`, asks the `JobFactory`. `ClassHandlers` resolves only classes in its allow-list that are
  assignable to `Job`, by no-argument constructor. `MissingHandlerCache` keeps `(handler -> expiry)` using
  `StoreClock`-independent monotonic time from the injected `Clock`.
- **Rationale**: Directly from design sections 5.7, 5.8 and 7.6; no new technology.
- **Alternatives considered**: Scanning for all classes on the class path (slow and unsafe).

## R12. Java friendliness

- **Decision**: `@JvmStatic` factories on `Schedule`/`JobSpec`, `@JvmOverloads` where defaults exist, `fun interface` for
  `Job`; one Java smoke test in `travako-engine` that builds an engine and schedules a job.
- **Rationale**: Design goal 6 ("Java-friendly API") needs a test or it will regress.
- **Alternatives considered**: Kotlin-only tests (hide Java awkwardness).

## R13. Build structure and versions

- **Decision**: Rework the root `pom.xml` so that it lists only the v4 modules, keeps Kotlin `2.3.20` and Java 21, and
  moves plugin settings into `pluginManagement`: Kotlin compiler plugin (no `spring`/`all-open`/`jpa` plugins and no `kapt`
  for these modules), `maven-enforcer-plugin` 3.7.0, `maven-antrun-plugin` for detekt, and surefire. The `radix` BOM
  import and the Spring Boot parent dependency management are removed for these modules. Module versions stay controlled
  by the existing release tooling.
- **Rationale**: The current root POM carries v3 concerns (Spring plugins, kapt, radix BOM) that the constitution
  forbids in the core modules.
- **Alternatives considered**: A new parent POM for the core modules only (two parents to maintain).

## R14. Resolved clarifications

No `[NEEDS CLARIFICATION]` markers remained in the spec. Open design questions that this plan closes for 4.0:
cron parser (R9: built in), run history (out of scope; only `last_fire_at` and `last_error`), params type (text
key-value pairs).
