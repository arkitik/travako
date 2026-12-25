# Tasks: Spring Boot Starter

**Input**: Design documents in `specs/003-spring-boot-starter/` (plan.md, spec.md, research.md, data-model.md, contracts/starter-api.md, quickstart.md)

**Prerequisites**: plan.md, spec.md. Constitution: `.specify/memory/constitution.md` 1.0.1.

**Tests**: INCLUDED, written first. Constitution Principle V: a same-named test class per class with behaviour.
Nothing was run by the author of these tasks (the checkboxes mean "written"); Travako-QC runs the build.

## Format: `[ID] [P?] [Story] Description`

- **[P]**: can run in parallel; **[Story]**: US1 to US5 from spec.md; none for Setup, Foundational and Polish
- Field constraints are cited as `data-model.md Settings` rows and are not restated.
- Paths: `P` = `io/arkitik/travako/spring`; module dir `travako-starter/travako-starter-spring/`; sources in
  `src/main/kotlin/P`, tests in `src/test/kotlin/P`.

---

## Phase 1: Module and tooling

- [x] T001 Root `pom.xml`: `spring-boot.version` 4.0.5; module `travako-starter` (the sample is not a root module, decision 2). Create `travako-starter/pom.xml` (aggregator) and `travako-starter/travako-starter-spring/pom.xml` (engine, exposed, `spring-boot-autoconfigure`, `spring-boot-jdbc`, `kotlin-reflect`, optional `micrometer-core`; test: `spring-boot-test`, tck, H2, HikariCP, ArchUnit, `slf4j-simple`; Boot BOM imported in this module only)
- [x] T002 [P] Enforcer in the starter POM: ban `org.springframework.boot:spring-boot-configuration-processor` and kapt (no annotation processing, FR-006); `travako-core-exposed` and `travako-engine` bans stay as they are
- [x] T003 [P] `PackageRulesTest.kt`: the starter has no class in `store.exposed` internals, no engine internals, defines no annotation (`isAnnotation` is false for every class of the package) and no class named like scheduling or store logic (SC-004, FR-006, FR-011)

## Phase 2: Settings (US3, blocks every story)

**Purpose**: the bound settings and their validation, used by everything else.

- [x] T004 [US3] `TravakoPropertiesTest.kt` then `TravakoProperties.kt`: defaults of `data-model.md Settings` with only `cluster` set; relaxed binding of durations, enums and lists; unknown v3 keys are ignored
- [x] T005 [US3] `PropertyRulesTest.kt` then `PropertyRules.kt`: one test per rule of `data-model.md Settings` (missing cluster, blank cluster, workers 0, poll max below min, lease below three heartbeats with the explaining message, negative shutdown timeout, bad table prefix, blank package); each failure is an `InvalidConfigurationPropertyValueException` naming `arkitik.travako.<key>` (SC-002, FR-002, FR-009)
- [x] T006 [P] [US3] `ConfigurationMetadataTest.kt` then `src/main/resources/META-INF/spring-configuration-metadata.json`: every property of `data-model.md Settings` is in the file with the default of `TravakoProperties` (FR-009)

## Phase 3: Store and discovery (US2, US3)

- [x] T007 [US3] `StoreDataSourcesTest.kt` then `StoreDataSources.kt`: the order of research R6 (dedicated pool, named bean, single or primary bean); several beans and none chosen fails naming `store.exposed.data-source-bean`; no bean fails with the three alternatives; the dedicated pool is closed with the store
- [x] T008 [US3] `TravakoStoreAutoConfigurationTest.kt` then `TravakoStoreAutoConfiguration.kt`: the default `ExposedStore` carries prefix, schema mode and claim strategy of the settings; an application `TravakoStore` bean replaces it and no data source is needed (FR-003)
- [x] T009 [US2] `JobBeansTest.kt` then `JobBeans.kt`: a job bean is registered under bean name and `class:` name; proxies use the user class; two beans of one class fail naming both; a prototype bean is skipped with a WARN naming it (FR-004, FR-013)
- [x] T010 [US2] `BeanJobFactoryTest.kt` then `BeanJobFactory.kt`: a unique singleton bean of the class is returned; a non-bean class in an allowed package is created; a class outside the list and a non-`Job` class give null (FR-007)

## Phase 4: Engine and lifecycle (US1, US2)

- [x] T011 [US1] `TravakoLifecycleTest.kt` then `TravakoLifecycle.kt`: handlers are registered before `start()`; `stop` itself closes once (observed on a recording store) and then calls the callback; the phase is `DEFAULT_PHASE - 2048 - 100` (below the web server's start/stop and graceful phases); the stop order against web-server probes (`LifecycleOrderTest`); a failing start propagates; the WARN when `shutdown-timeout` is not below the Spring phase timeout names both keys (FR-001)
- [x] T012 [US1] [US2] `TravakoAutoConfigurationTest.kt` then `TravakoAutoConfiguration.kt` (+ imports file): one dependency and the cluster give a started engine; the facade bean is injectable and a job bean can inject it; `sync` modes `declared-wins`, `create-only`, `off`; a spec without a handler bean starts the application; user listeners are passed to the engine; a missing cluster fails with the message (FR-002, FR-005, FR-008)
- [x] T013 [US1] [US2] `SpringBootEndToEndTest.kt`: a real `SpringApplication` on H2 with one job bean and one spec bean runs the job; a runtime-created job survives a restart; stopping the context hands back and deregisters; a class handler of a bean runs, one outside the list is handed back and reported (US1 scenarios 1 to 3, US2 scenarios 1 to 4)

## Phase 5: Metrics (US4)

- [x] T014 [US4] `TravakoMetricsTest.kt` then `TravakoMetrics.kt` and `TravakoMetricsAutoConfiguration.kt`: with a `SimpleMeterRegistry` bean each metric of the contract is published by the matching listener event; `metrics.enabled=false` publishes nothing (FR-010); `travako.workers.queue` and `travako.poll.claimed` are not built (research R9)
- [x] T015 [P] [US4] `NoMicrometerTest.kt`: a class loader that hides `io.micrometer` starts the application normally and has no metrics bean (SC-005)

## Phase 6: Sample and docs (US5, polish)

- [x] T016 [US5] `samples/travako-sample-spring`: POM, `SampleApplication.kt`, `SampleJobs.kt`, `application.yml`, `docker-compose.yml` (credentials from environment variables), README with the three-instance guide: build with `mvn -f`, starter installed first, node 1 creates the schema, keep-alive, fixed jar name (FR-012, SC-003)
- [x] T017 [P] `travako-starter/travako-starter-spring/README.md`; root `README.md` module list; design doc 4.1, 5.6, 10 and 11 brought in line with the code (new key, metrics list, lifecycle); `specs/003-spring-boot-starter/quickstart.md` steps marked NOT RUN until QC runs them
- [x] T018 Report `.handoffs/003-expert-report.md` and `git diff --stat` limited to the allowed paths

## Phase 7: Round 2 (QC findings and owner decisions)

- [x] T019 Build fixes: `ShutdownBudget` nullable `orElse`, `EngineAssembler` keeps the cause, `openStore` closes the pool without a generic catch, test API fixes (`InvalidConfigurationPropertyValueException.name`, ArchUnit predicates, `h2Source`), detekt findings, the `runner_state` column and a JSON-library-free metadata reader (`ConfigurationMetadataTest`)
- [x] T020 [US1] `OwnBeansTest.kt`: own `Travako`, `travakoLifecycle` beans win; `List<JobSpec>` / `Set<JobSpec>` beans are discovered (`EngineAssembler`, FR-004, FR-008)
- [x] T021 [US1] `LifecycleOrderTest.kt` and `TravakoLifecycleTest.kt`: stop itself closes the engine, phase `DEFAULT_PHASE - 2048 - 100`, stop order against web-server probes at the real phases
- [x] T022 [US5] Sample out of the root modules, fixed jar name, `spring.main.keep-alive`, schema created by node 1 only; docs (R10, R12)

## Phase 8: Round 3 (QC round 2 findings, owner decision 5)

- [x] T023 Test compile and detekt: nullable `reason` handled in `PropertyRulesTest`, `StoreDataSourcesTest`, `TravakoAutoConfigurationTest` (`reason.orEmpty()`), `Supplier<SmartLifecycle>` typing in `LifecycleOrderTest`, unused import in `BeanJobFactoryTest`
- [x] T024 [US1] Lifecycle phase `DEFAULT_PHASE - 2048 - 100` from the real web-server phases; `LifecycleOrderTest` against the real graceful constant (test dependency `spring-boot-web-server`) and a pool probe; docs (research R4, contracts, design 5.6, starter README)
- [x] T025 [US2] `SpecBeans.kt`, `SpecBeansTest.kt`: one key is one job (identical: WARN; different: startup fails naming key and both beans), arrays/maps/untyped collections named in a WARN; docs
- [x] T027 Round 4: Oracle test grant and fallback WARN, detekt fixes, `withRelease`, name-based Oracle lock (specs/002 T055)
- [x] T026 Concurrent schema creation (spec 002 follow-up, decision 5) in `travako-core-exposed`, see specs/002 T054; sample and starter READMEs: "create once" is now optional guidance
