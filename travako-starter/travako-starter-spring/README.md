# travako-starter-spring

Spring Boot 4 auto-configuration for Travako v4. Add the dependency, set `arkitik.travako.cluster`, and every `Job`
bean becomes a handler and every `JobSpec` bean a declared job. No annotations, no annotation processing.

Not run by the author; QC verifies it (see `specs/003-spring-boot-starter/quickstart.md`).

## Use

```kotlin
@Bean fun report(): Job = Job { ctx -> /* ... */ }
@Bean fun reportSpec(): JobSpec = JobSpec.builder("nightly", "report").schedule(Schedule.cron("0 0 2 * * *")).build()
// or several at once: a List<JobSpec> or Set<JobSpec> bean is read element by element
```

```yaml
arkitik.travako.cluster: billing
```

## Beans

`TravakoStoreAutoConfiguration` creates the `TravakoStore` (Exposed) from the application's `DataSource` unless you
define your own `TravakoStore`. `TravakoAutoConfiguration` creates the `Travako` facade and starts it in a
`SmartLifecycle` after the context is ready; closing the context stops it. `TravakoMetricsAutoConfiguration` binds
Micrometer when `micrometer-core` and a `MeterRegistry` are present.

## Settings

Prefix `arkitik.travako`; the full list with defaults is in `META-INF/spring-configuration-metadata.json` and
`docs/design/v4-design.md` section 10. Invalid values stop startup with Boot's
`InvalidConfigurationPropertyValueException` naming the key. Extras:

- `store.exposed.datasource.*`: a dedicated pool owned (and closed) by the store.
- `store.exposed.data-source-bean`: pick one of several `DataSource` beans.
- `class-handlers.enabled` / `instantiate-packages`: resolve `class:<FQCN>` handlers from beans, or by reflection for
  allow-listed packages.

An own `Travako`, `TravakoStore` bean, or a bean named `travakoLifecycle` / `travakoMetrics`, replaces the starter's.
With an own `Travako` the metrics listener is not attached; add your own listeners to it.

## Shutdown order

The lifecycle phase is `DEFAULT_PHASE - 2048 - 100`, lower than the web server's phases (spring-boot-web-server 4.0.5:
graceful shutdown `DEFAULT_PHASE - 1024`, web server start and stop `DEFAULT_PHASE - 2048`). Spring starts phases from low
to high and stops them from high to low, so on stop the web server first stops accepting and drains, then it stops, then
the engine closes and hands its running jobs back, and the connection pool is closed last: bean destruction follows the
lifecycle stop. On start the engine runs before the web server accepts traffic.

## Notes

- A non-singleton `Job` bean is skipped with a WARN. Two `Job` beans of the same class fail startup.
- One job key is one job: the same `JobSpec` declared twice (a bean and a list entry, or two beans) is merged with a WARN
  naming the key; two different specs with one key fail startup naming the key and both beans. A bean that holds specs
  as an array, a map or an untyped collection (`List<*>`) is not read: a WARN names the bean (declare `List<JobSpec>`).
- Keep `spring.lifecycle.timeout-per-shutdown-phase` at least as long as `arkitik.travako.shutdown-timeout` (both 30 s by default); startup warns when the Travako one is longer.
- A context that is stopped and started again (`stop()` then `start()`, CRaC) starts a new engine over the same store: jobs are kept, job beans are registered again; handlers you registered by hand on the facade are not. This is for the engine the starter creates. If you define your own `Travako` bean, its engine is closed for good when the context stops: the start after that does not fail the context but logs a WARN and runs no jobs, so restart the application instead.
- Metrics published: `travako.jobs.executions`, `.skipped`, `.misfires`, `.lease.lost`, `.handler.missing`,
  `travako.store.errors`, `travako.workers.active`, `travako.jobs.orphaned`. Misfires and the active-workers gauge are
  approximations derived from listener events. Meters are tagged by handler and outcome, never by job key.
- Accepted limits: `travako.poll.claimed` and `travako.workers.queue` are not published.
- `store.exposed.schema-mode: create` is safe when several nodes start at once (the store serializes creation with a
  database lock; see design 6.4). On Oracle this needs `EXECUTE ON SYS.DBMS_LOCK` for the database user; without it the
  store logs a WARN and concurrent first starts are unprotected. It is for development and prototypes; production:
  Liquibase and `validate`.
- Sample: `samples/travako-sample-spring`. It is not in the root build: install the starter first
  (`mvn -pl travako-starter/travako-starter-spring -am install -DskipTests`), then
  `mvn -f samples/travako-sample-spring/pom.xml package`; see its README.
