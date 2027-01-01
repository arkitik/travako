# Research: Spring Boot Starter

Decisions that the design document leaves open. Each has a default; those marked **owner** are flagged in the report for
confirmation and can change without changing the rest.

## R1. Spring Boot version and module layout

- **Decision**: Spring Boot **4.0.5** (the v3 value and the spec assumption "Spring Boot 4 line"); property
  `spring-boot.version` in the root POM, the `spring-boot-dependencies` BOM imported only in the starter and the sample.
  Boot 4 is modular: `spring-boot-autoconfigure` (`@AutoConfiguration`, conditions), `spring-boot-jdbc`
  (`org.springframework.boot.jdbc.autoconfigure.DataSourceProperties`), `spring-boot` (binding, lifecycle).
- **Rationale**: The BOM in the root would change slf4j, JUnit, Kotlin and driver versions of the existing modules.
- **Alternatives**: Boot 4.1/4.2 (present in the local repository): not the v3 line; one property change later.

## R2. Auto-configuration shape

- **Decision**: Three `@AutoConfiguration` classes listed in `AutoConfiguration.imports`:
  `TravakoStoreAutoConfiguration` (default store; before the next one), `TravakoAutoConfiguration` (engine, facade,
  lifecycle, class-handler factory), `TravakoMetricsAutoConfiguration` (Micrometer; `@ConditionalOnClass` by name).
  `@AutoConfiguration` is Spring's annotation; Travako defines none (FR-006).
- **Rationale**: The default store must be created or skipped before the engine asks for a `TravakoStore`
  (`@ConditionalOnMissingBean` sees the application's own bean because auto-configuration runs after user
  configuration). Metrics classes load only when Micrometer is present (SC-005).

## R3. Prefix and properties

- **Decision**: Prefix `arkitik.travako`, keys exactly as design 10. A Kotlin class with constructor binding
  (`kotlin-reflect`); defaults are the Kotlin defaults. Relaxed binding gives `declared-wins`, `5s`, `PT5S`. The
  configuration metadata is a hand-written JSON file (no kapt, no annotation processor); a test compares its defaults
  with the class so that they cannot drift.
- **New key**: `store.exposed.data-source-bean` (**owner**, R6).
- **Removed v3 keys**: not bound (the binder ignores them); the migration guide of spec 004 lists them.

## R4. Lifecycle: when the scheduler starts and stops

- **Decision**: One `SmartLifecycle` bean (`isAutoStartup`, phase `DEFAULT_PHASE - 2048 - 100`): `start()` registers the
  handlers and calls `Travako.start()` after all singletons exist (so a job bean that needs the facade cannot make a
  cycle: handlers are registered at start, not while the engine bean is built); `stop(callback)` calls the engine's
  idempotent `close()` and then the callback. Real values (spring-boot-web-server 4.0.5, read from the jar by QC and
  re-checked with javap): `WebServerGracefulShutdownLifecycle.SMART_LIFECYCLE_PHASE` = `DEFAULT_PHASE - 1024`, the web
  server's start/stop lifecycle = `DEFAULT_PHASE - 2048`. Start runs from the lowest phase up, stop from the highest down,
  so the engine (lower than both) starts before the web server accepts traffic and on stop closes after the web server
  has stopped accepting, drained and stopped, and before bean destruction closes the `DataSource` (the context destroys
  beans after the lifecycle stop). The earlier `DEFAULT_PHASE - 100` stopped the engine BEFORE the drain: wrong. The
  phase is pinned by `LifecycleOrderTest` (probes at the real graceful constant, read from the public class, and at the
  literal web-server phase) and `TravakoLifecycleTest`.
- **Consequence**: Spring waits `spring.lifecycle.timeout-per-shutdown-phase` (default 30 s) for the callback; the
  engine's `shutdown-timeout` default is also 30 s. The starter logs a WARN at start when `shutdown-timeout` is not
  below the Spring phase timeout, naming both keys (documented in the quick start).
- **Failure**: a failing `Travako.start()` (store down, duplicate runner id) fails the context; the context's stop calls
  `close()`.
- **Facade bean**: Spring's inferred `close` destroy method is kept as an idempotent safety net; the lifecycle's `stop()` closes first.

## R5. Declaring jobs: beans, not annotations

- **Decision**: `Job` singleton beans become handlers under the **bean name** and `class:<user class FQCN>` (proxies
  are unwrapped with `ClassUtils.getUserClass`). `JobSpec` beans (any number, any configuration class) and the elements of `List<JobSpec>` / `Set<JobSpec>` beans
  are passed to the builder's `job(spec)`; the engine syncs them according to `sync`. Specs are read in bean-registration order, single beans first, then collection entries. **One key is one job** (round 3): the same spec declared twice is merged with a WARN naming the key; different specs with one key fail the start naming the key and both beans. Arrays, maps and untyped collections are not read: a WARN names the bean.
- **Duplicates (FR-013)**: two beans of one class are handlers by bean name only; a WARN names them and the class name
  that is not registered (until 2027-01-01 the start failed). A bean named like the `class:` name of another bean fails
  the start, naming both.
  Two beans with one bean name is rejected by Spring itself (bean definition overriding is off by default in Boot); the
  test asserts the failure names both definitions.
- **Non-singleton Job beans (**owner**)**: skipped with a WARN that names the bean and says prototypes are unsupported,
  and not registered (a job whose handler is missing is reported by the engine as having no live handler; the
  application still starts).
- **Job spec without a handler bean**: created; the engine reports it (`onHandlerMissing`, orphaned gauge).

## R6. Choosing the store and its data source

- **Decision**: A `TravakoStore` bean from the application wins (`@ConditionalOnMissingBean`), as do an own `Travako` bean and beans
  named `travakoLifecycle` / `travakoMetrics`. Otherwise
  `ExposedStore(dataSource, config)` where the data source is chosen in this order: (1)
  `store.exposed.datasource.url` set: a dedicated pool built from Spring's `DataSourceProperties` (bound under
  `store.exposed.datasource.*`), owned and closed by the starter, and **not** published as a `DataSource` bean (it would
  switch off Boot's own data source); (2) `store.exposed.data-source-bean` names the bean; (3) the single or primary
  `DataSource` bean. With several beans and no primary and no name, or none at all, startup fails with a message that
  names `store.exposed.data-source-bean`, the beans found and the alternatives.
- **New key `data-source-bean` (**owner**)**: the design table has no selector for several data sources, but the spec
  requires one to be "documented and tested" (edge case).
- **Alternatives**: `@Qualifier` on a custom bean only: still possible through the custom-store route.

## R7. Class handlers

- **Decision**: `class-handlers.enabled=false` passes no `JobFactory` to the engine. Otherwise `BeanJobFactory`: a
  `Job` subtype that exists as a unique singleton bean is returned; any other class only when its package is in
  `class-handlers.instantiate-packages` (the engine's `ClassHandlers.allow(...)`); else null, and the engine hands the
  job back and reports it (`onHandlerMissing`). Bean classes are also registered by name (R5), so the factory is the
  fallback for beans created lazily.

## R8. Validation and error messages

- **Decision**: `PropertyRules` checks every setting and throws Boot's
  `InvalidConfigurationPropertyValueException(name, value, reason)`, which Boot prints with its failure analyzer as
  "Property: arkitik.travako.lease / Value: ... / Reason: ...". The cluster is required; `lease` below three heartbeats
  gets a message that explains the rule. Anything the engine or the store config rejects after that
  (`IllegalArgumentException`) is wrapped with the prefix so no message loses its setting name.
- **Alternatives**: `@Validated` + Jakarta Validation: an extra dependency and generic messages.

## R9. Metrics

- **Decision**: `TravakoMetrics` is a `TravakoListener` bean (the engine receives every `TravakoListener` bean) that
  binds to the application's `MeterRegistry` in `afterSingletonsInstantiated` (independent of auto-configuration order).
  From listener events alone: `travako.jobs.executions` (timer; `handler`, `outcome` = `success`, `failure`,
  `retry`; the start time is kept from `onStarted`), `travako.jobs.skipped` (counter, from `onSkipped`),
  `travako.jobs.misfires` (counter: a claim whose scheduled time is older than `misfire-threshold`),
  `travako.jobs.lease.lost`, `travako.store.errors` (tag `operation`), `travako.jobs.handler.missing`,
  `travako.workers.active` (gauge: started minus finished runs). `travako.jobs.orphaned` is a gauge that asks the facade for WAITING jobs whose handler this node has not
  registered, at most once every 30 s.
- **Not built (owner)**: `travako.poll.claimed` (nothing in the listener SPI reports the size of a poll) and
  `travako.workers.queue` (`onClaimed` and `onStarted` fire together on the worker thread, so the queue depth is not
  observable). Both need an engine hook, which this feature does not change. `travako.workers.active` is derived and
  approximate (a run cut short by shutdown has no end event).
- **Without Micrometer**: nothing in the metrics classes is loaded (`@ConditionalOnClass(name = ...)`).

## R10. Sample application

- **Decision**: `samples/travako-sample-spring` (**owner**: outside the starter module): a Kotlin Spring Boot application
  with two jobs and PostgreSQL through `docker-compose.yml`; credentials come from environment variables, none in files.
  The sample is not in the root `<modules>` (owner decision 2: never built by CI, never published); it needs the starter
  installed first and is built with `mvn -f samples/travako-sample-spring/pom.xml`. `spring.main.keep-alive=true` keeps
  the JVM running without a web server. The sample runs with `schema-mode: create` and the three nodes may start together:
  the store serializes the creation with a database lock (owner decision 5, round 3; it replaced the round-2 "create
  once" workaround). Production uses the Liquibase module and `validate`. The README is the
  three-instance guide with the expected take-over time (lease 30 s plus a heartbeat 10 s: 40 s, SC-003).

## R11. Out of scope (stated, not built)

Actuator health indicator and endpoints; a web UI; `@EnableTravako`-style switches; v3 `JobInstanceBean` support;
kapt metadata generation.

## R12. Accepted decisions and known limits (owner, 2026-12-25)

1. **Metrics gap**: `travako.poll.claimed` and `travako.workers.queue` are not built (the listener SPI cannot supply
   them; an engine hook is a later spec). `travako.jobs.misfires` and `travako.workers.active` are approximate.
2. **Sample**: stays at `samples/travako-sample-spring`, outside the root `<modules>` (R10).
3. **New key** `store.exposed.data-source-bean` selects among several `DataSource` beans (R6).
4. **Prototype `Job` beans** are skipped with a WARN, not rejected (R5).
5. **Concurrent first start** (decision 5, round 3): `SchemaMode.CREATE` of the exposed store is now serialized by a
   database lock (a spec 002 follow-up, commit it on its own); see specs/002 research R2.
