# Implementation Plan: Spring Boot Starter

**Branch**: `003-spring-boot-starter` | **Date**: 2026-12-24 | **Spec**: [spec.md](./spec.md)

## Summary

Ship `travako-starter/travako-starter-spring`: a thin Spring Boot auto-configuration that turns one dependency and one
setting (`arkitik.travako.cluster`) into a running scheduler. It collects `Job` beans as handlers, `JobSpec` beans as
declared jobs, builds the engine of spec 001 over the default store of spec 002 (the application's `DataSource`),
starts it when the context is ready and closes it gracefully when the context stops, validates every setting at startup
and, when Micrometer is present, publishes metrics. A sample application and a three-instance guide complete it. The
technical source is `docs/design/v4-design.md`, sections 5.6, 10 and 11; decisions are in [research.md](./research.md).

## Technical Context

**Language/Version**: Kotlin 2.3.20, JVM 21 (as specs 001 and 002).

**Primary Dependencies**: `travako-engine`, `travako-core-store-exposed`, `spring-boot-autoconfigure`, `spring-boot-jdbc`
(for `DataSourceProperties` of the optional dedicated pool), `kotlin-reflect` (constructor binding of Kotlin classes),
all of Spring Boot **4.0.5** (the v3 line; the BOM is imported in the starter modules only, so no other module changes
version). `micrometer-core` is **optional**. No other dependency; no annotation processor (the configuration metadata is
a hand-written JSON file). Test scope: `spring-boot-test` (`ApplicationContextRunner`), `travako-core-tck` (in-memory
store), H2, HikariCP, Micrometer, JUnit 5, ArchUnit, `slf4j-simple`.

**Storage**: none of its own; it passes the `DataSource` to `ExposedStore`.

**Testing**: `ApplicationContextRunner` tests per requirement (no web server); one `SpringApplication` end-to-end test
on H2 that runs a real job and stops gracefully; Micrometer tests with and without the class on the classpath (a test
class loader that hides `io.micrometer`); the three-instance take-over is a documented manual step in the sample.

**Target Platform**: JVM 21, Spring Boot 4.0.x applications.

**Project Type**: Library; Maven aggregator `travako-starter` with one jar module `travako-starter-spring`, plus the
sample `samples/travako-sample-spring` (not published).

**Performance Goals**: none beyond the engine; start-up cost is bean discovery.

**Constraints**: constitution limits (150-line classes, 20-line functions, at most 4 parameters, complexity 8, at most
10 functions per class), `explicitApi()` strict, `internal` by default, no annotation defined by Travako, no scheduling
or store logic (FR-011), engine and store stay Spring-free.

**Scale/Scope**: about 10 production classes; one test class per class with behaviour.

## Constitution Check

*GATE: Must pass before Phase 0 research. Re-check after Phase 1 design.* Checked against constitution 1.0.1.

| Principle / rule                                  | Status | How the plan complies                                                                                                                                                                |
|---------------------------------------------------|--------|--------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------|
| I. Single responsibility, small units             | Pass   | One class per job: properties, rules, store choice, bean discovery, class-handler factory, lifecycle, metrics; detekt enforces the limits.                                           |
| II. Two layers, few interfaces, `internal` default | Pass   | No new interface. Public: `TravakoProperties` (bound settings), `TravakoAutoConfiguration`, `TravakoStoreAutoConfiguration`, `TravakoMetricsAutoConfiguration`; everything else `internal`. |
| III. Framework-free core                          | Pass   | Spring appears only in the starter; the Enforcer bans in engine, store and exposed stay; ArchUnit proves the starter has no scheduling or store logic (SC-004).                      |
| IV. Correct under failure by construction         | Pass   | Handlers are registered before `start()`, `start()` and `close()` are the engine's own idempotent calls; a failing start fails the context; stop waits for the engine (R4).          |
| V. Test-first, contract-verified                  | Pass   | A same-named test class per class; tests are written first (tasks); the in-memory store keeps most tests off the database.                                                            |
| Technology and structure constraints              | Pass   | Package `io.arkitik.travako.spring`, flat; module listed in design 4.1 (`travako-starter/travako-starter-spring`); no constitution amendment.                                         |

**Gate result**: Passed. **Re-check after design (Phase 1)**: Pass; the design adds no layer, and its public surface is
the four classes named in [contracts/starter-api.md](./contracts/starter-api.md).

## Project Structure

### Documentation (this feature)

```text
specs/003-spring-boot-starter/
├── spec.md  plan.md  research.md  data-model.md  quickstart.md  tasks.md
├── contracts/starter-api.md         # public API, properties, bean contract, errors, metrics
└── checklists/requirements.md
```

### Source Code (repository root)

```text
travako-starter/                              # aggregator POM
└── travako-starter-spring/                   # io.arkitik.travako.spring
    ├── pom.xml                               # Boot BOM (module only), engine, exposed; Enforcer: no annotation processors
    └── src/
        ├── main/kotlin/io/arkitik/travako/spring/
        │   ├── TravakoProperties.kt  PropertyRules.kt                 # settings and their validation
        │   ├── TravakoAutoConfiguration.kt                            # engine, facade, lifecycle, class-handler factory
        │   ├── TravakoStoreAutoConfiguration.kt  StoreDataSources.kt  # default store, data source choice, dedicated pool
        │   ├── JobBeans.kt  BeanJobFactory.kt  TravakoLifecycle.kt    # discovery, class handlers, start and stop
        │   ├── EngineAssembler.kt  OwnedStore.kt  ShutdownBudget.kt   # engine wiring, pool ownership, phase-timeout warning
        │   ├── OrphanCount.kt                                         # cached orphan gauge source
        │   └── TravakoMetricsAutoConfiguration.kt  TravakoMetrics.kt  # optional Micrometer
        ├── main/resources/META-INF/
        │   ├── spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports
        │   └── spring-configuration-metadata.json                     # hand-written property metadata
        └── test/kotlin/io/arkitik/travako/spring/
            ├── TravakoPropertiesTest  PropertyRulesTest  JobBeansTest  BeanJobFactoryTest  TravakoLifecycleTest
            ├── StoreDataSourcesTest  TravakoAutoConfigurationTest  TravakoMetricsTest  NoMicrometerTest
            ├── SpringBootEndToEndTest  ConfigurationMetadataTest  PackageRulesTest
            ├── TestKit  fixtures/Fixtures (jobs, InitProbe)           # shared test helpers

samples/travako-sample-spring/                # not published; three-instance guide in its README
├── pom.xml  README.md  docker-compose.yml
└── src/main/kotlin/io/arkitik/travako/sample/  SampleApplication.kt  SampleJobs.kt
    src/main/resources/application.yml
```

**Structure Decision**: One new jar module under a new aggregator, as design 4.1 says; the sample lives under `samples/` and is
**not** a root module (owner decision 2: never built by CI, never published; built with `mvn -f`). The root POM gets
one `<module>` line and the Spring Boot version property; the Boot BOM is imported only in the starter and the sample
(importing it in the root would move the versions of every existing module).

## Delivery order

1. **Module and tooling**: aggregator, starter POM, Enforcer, ArchUnit, empty auto-configuration imports.
2. **Settings**: `TravakoProperties`, `PropertyRules`, configuration metadata (US3, FR-002, FR-009).
3. **Store and discovery**: `StoreDataSources`, `TravakoStoreAutoConfiguration`, `JobBeans`, `BeanJobFactory` (US2, FR-003
   to FR-007, FR-013).
4. **Engine and lifecycle**: `TravakoAutoConfiguration`, `TravakoLifecycle` (US1, FR-001, FR-008).
5. **Metrics**: `TravakoMetrics` and its auto-configuration, tests with and without Micrometer (US4, FR-010).
6. **Sample and docs**: sample application, guide, READMEs, design doc sections (US5, FR-012).

## Complexity Tracking

| Violation | Why Needed | Simpler Alternative Rejected Because |
|-----------|------------|--------------------------------------|
| none      |            |                                      |
