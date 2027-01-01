# Contract: the starter

Package `io.arkitik.travako.spring`, module `travako-starter/travako-starter-spring`. Everything not listed here is
`internal`.

## Public API

| Type                                   | Role                                                                                              |
|----------------------------------------|---------------------------------------------------------------------------------------------------|
| `TravakoProperties`                    | The bound settings (`arkitik.travako`); injectable; a data class with nested data classes        |
| `TravakoAutoConfiguration`             | Engine, `Travako` facade, lifecycle, class-handler factory                                        |
| `TravakoStoreAutoConfiguration`        | The default `ExposedStore`, only when the application has no `TravakoStore` bean                  |
| `TravakoMetricsAutoConfiguration`      | Micrometer metrics, only when Micrometer and its registry are present and `metrics.enabled`      |

No annotation, no interface, no base class is defined for applications.

## Beans the application gets

| Bean                  | Type          | Notes                                                                                           |
|-----------------------|---------------|-------------------------------------------------------------------------------------------------|
| `travako`             | `Travako`     | The facade (FR-008); `start()` and `close()` belong to the lifecycle, do not call them          |
| `travakoStore`        | `TravakoStore`| Only when the application defines none (FR-003)                                                 |
| the properties bean (by type) | `TravakoProperties` | Validated at startup                                                                      |
| `travakoMetrics`      | `TravakoListener` | Only with Micrometer                                                                        |

The application may add any number of `TravakoListener` beans; the engine receives all of them.

## What the application declares

- A `Job` bean (singleton) is a handler under its bean name and under `class:<FQCN>` (FR-004).
- A `JobSpec` bean, and every element of a `List<JobSpec>` or `Set<JobSpec>` bean, is a declared job, applied at start
  according to `sync` (FR-005). A collection bean must declare its element type (`List<JobSpec>`). One key is one
  job: the same spec declared twice is merged with a WARN naming the key; two different specs with one key fail the start
  with `BeanInitializationException` naming the key and both beans. A bean that holds specs as an array, a `Map` or an
  untyped collection is not read; a WARN names the bean.
- A `TravakoStore` bean replaces the default store. A `Travako` bean replaces the one the starter builds (the starter's
  lifecycle still registers handlers and starts it; metrics listeners are then the application's own to add). A bean
  named `travakoLifecycle` replaces the starter's start/stop, and one named `travakoMetrics` the metrics listener.
- A job bean may inject the `Travako` facade directly: handlers are registered at start, after every singleton
  exists, so there is no cycle (research R4).

## Startup behaviour

1. Properties are bound and validated (`PropertyRules`); the first invalid one fails the start with
   `InvalidConfigurationPropertyValueException` naming `arkitik.travako.<key>`.
2. The store is chosen (research R6).
3. The engine is built with `workers`, the `EngineConfig` of the settings, the `JobSpec` beans, every `TravakoListener`
   bean and, unless `class-handlers.enabled=false`, the `BeanJobFactory`.
4. When the context is ready (`SmartLifecycle.start`): `Job` beans are registered as handlers (duplicate names fail with
   both bean names), then `Travako.start()`. A failure here fails the context.
5. On stop: `Travako.close()` (the engine stops polling, waits up to `shutdown-timeout`, hands back unfinished jobs,
   deregisters), then the context goes on. Order (phases start from low to high and stop from high to low): the web
   server's graceful shutdown is at `DEFAULT_PHASE - 1024` and its start/stop at `DEFAULT_PHASE - 2048`
   (spring-boot-web-server 4.0.5); the engine is at `DEFAULT_PHASE - 2048 - 100`. On stop: graceful drain, web server
   stop, engine close, then the connection pool when the beans are destroyed. On start the engine runs before the web
   server accepts traffic.

## Errors

| Situation                                      | Result                                                                                   |
|------------------------------------------------|------------------------------------------------------------------------------------------|
| `cluster` missing or blank                     | context fails; names `arkitik.travako.cluster`                                           |
| `lease` below 3 x `heartbeat`                  | context fails; names `lease` and `heartbeat` and explains the rule                       |
| any other invalid setting                      | context fails; names the key and the value                                               |
| several `DataSource` beans, none chosen        | context fails; names the beans and `store.exposed.data-source-bean`                      |
| no `DataSource` and no `TravakoStore`          | context fails; says to add a data source, the dedicated `datasource.url`, or a store     |
| two job beans, one class                       | context fails; names both beans                                                          |
| non-singleton job bean                         | WARN naming the bean; not registered; the application starts                             |
| job spec whose handler no bean provides        | job is created; the engine reports it; the application starts                            |
| class handler not a bean, not allow-listed     | handed back and reported by the engine (`onHandlerMissing`)                              |

## Metrics (Micrometer present)

| Name                          | Type    | Tags                        | Source                                                      |
|-------------------------------|---------|-----------------------------|-------------------------------------------------------------|
| `travako.jobs.executions`     | timer   | `handler`, `outcome`        | `onSucceeded` (`success`), `onFailed` (`retry` or `failure`) |
| `travako.jobs.skipped`        | counter | none                        | `onSkipped`                                                 |
| `travako.jobs.misfires`       | counter | none                        | `onMisfire`                                                 |
| `travako.jobs.lease.lost`     | counter | none                        | `onLeaseLost`                                               |
| `travako.jobs.handler.missing`| counter | none                        | `onHandlerMissing`                                          |
| `travako.store.errors`        | counter | `operation`                 | `onStoreError`                                              |
| `travako.workers.active`      | gauge   | none                        | started minus finished runs                                 |
| `travako.jobs.orphaned`       | gauge   | none                        | WAITING jobs with no handler on this node (cached 30 s, at most 1,000) |

No meter is tagged with the job key: keys are unbounded. For per-job numbers on a small, fixed set of keys, register
your own `TravakoListener` bean.

`travako.poll.claimed` and `travako.workers.queue` of design 11 are not published (research R9); `travako.workers.active` is derived and approximate.
