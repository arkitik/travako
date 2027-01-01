# travako

A distributed job scheduler for the JVM. Several nodes share one database; each job runs on one node at a time, a node
that dies hands its jobs to the others, and nothing needs a leader.

## Modules (v4)

| Module                                    | Package                       | Purpose                                                                  |
|-------------------------------------------|-------------------------------|--------------------------------------------------------------------------|
| `travako-protocol`                        | `io.arkitik.travako`          | Public contract: `Job`, `Schedule`, `JobSpec`, the `Travako` facade, `JobView`, `JobFilter`, `TravakoListener`; no dependencies |
| `travako-core/travako-core-store`         | `io.arkitik.travako.store`    | The store SPI: five role interfaces (`StoreClock`, `RunnerStore`, `MaintenanceStore`, `JobStore`, `ClaimStore`) and the composite `TravakoStore` |
| `travako-core/travako-core-store-memory`  | `io.arkitik.travako.store.memory` | The reference `InMemoryStore` for tests, demos and prototypes (see its [README](travako-core/travako-core-store-memory/README.md)) |
| `travako-core/travako-core-tck`           | `io.arkitik.travako.store.tck`| Contract test suite for stores, `MutableClock` (see its [README](travako-core/travako-core-tck/README.md)) |
| `travako-core/travako-core-store-exposed`       | `io.arkitik.travako.store.exposed` | The default database store over Exposed (`ExposedStore`), checked by the contract suite on H2, PostgreSQL, MySQL and Oracle |
| `travako-engine`                          | `io.arkitik.travako.engine`   | The framework-free scheduling engine: `TravakoEngine.builder()` (see its [README](travako-engine/README.md)) |
| `travako-starter/travako-starter-spring`  | `io.arkitik.travako.spring`   | Spring Boot auto-configuration for the engine and the Exposed store (see its [README](travako-starter/travako-starter-spring/README.md)) |
| `samples/travako-sample-spring`           | `io.arkitik.travako.sample`   | Runnable sample application; not a reactor module, never built by CI or published (see its [README](samples/travako-sample-spring/README.md)) |
| `samples/travako-sample-plain`            | `io.arkitik.travako.sample.plain` | Runnable sample without Spring; not a reactor module (see its [README](samples/travako-sample-plain/README.md)) |
| `travako-liquibase`                       | `io.arkitik.travako.liquibase`| Liquibase changelogs: the v4 tables and the v3 to v4 data migration (see the [upgrade guide](docs/upgrade-v3-to-v4.md)) |

The build (`mvn verify`) enforces the code rules: detekt limits (`config/detekt/detekt.yml`), Maven Enforcer
dependency bans (no Spring, Exposed or radix in the core modules) and ArchUnit package rules. The design is in
[docs/design/v4-design.md](docs/design/v4-design.md).

Give the `DataSource` a socket timeout below `lease` (see [the database hangs](docs/troubleshooting.md#the-database-hangs)).

Something not behaving? See [troubleshooting](docs/troubleshooting.md).

## Quick start (Spring Boot 4)

Add the starter and a database driver; the application's own `DataSource` is used.

The latest release (the release workflow fills this in):

```xml
<properties>
    <arkitik.travako.version>0.0.0-SNAPSHOT</arkitik.travako.version>
</properties>
```

```xml
<dependency>
    <groupId>io.arkitik.travako</groupId>
    <artifactId>travako-starter-spring</artifactId>
    <version>${arkitik.travako.version}</version>
</dependency>
```

Declare what runs and when. Every `Job` bean is a handler; every `JobSpec` bean is a declared job. No annotations.

```kotlin
@Bean fun report(): Job = Job { ctx -> /* do the work; throw to fail */ }

@Bean fun reportSpec(): JobSpec =
    JobSpec.builder("nightly-report", "report").schedule(Schedule.cron("0 0 2 * * *")).build()
```

```yaml
arkitik.travako:
  cluster: billing          # the only required setting
  store.exposed.schema-mode: create   # prototypes only; production: the Liquibase changelog and validate
```

All settings, defaults, the shutdown order and the metrics are in the
[starter README](travako-starter/travako-starter-spring/README.md). A complete application with a three-instance
guide is in [samples/travako-sample-spring](samples/travako-sample-spring/README.md). Without Spring, build the engine
yourself: [travako-engine](travako-engine/README.md).

## Database schema

Production schemas belong to Liquibase. Add the changelog jar and include it from your master changelog:

```xml
<dependency>
    <groupId>io.arkitik.travako</groupId>
    <artifactId>travako-liquibase</artifactId>
    <version>${arkitik.travako.version}</version>
</dependency>
```

```xml
<include file="db/changelog/travako/travako-changelog-master.xml"/>
```

It creates `travako_job` and `travako_runner` with their indexes (a new install needs nothing else), and, when it finds a
v3 database, copies the v3 jobs into them. Parameters: `travako.table-prefix` (same value as
`arkitik.travako.store.exposed.table-prefix`), `travako.zone` (required when v3 jobs exist), `travako.batch-size`,
`travako.report-file`, `travako.new-install`, `travako.drop-v3`. v3 put an underscore after its table prefix (the v3
prefix `app` made `app_travako_job_instance`), so write `app_` in both prefix settings. The migration reads the v3
tables as released (v2.4.5, v3.0.3) and never alters them. Liquibase must be on the class path of whoever runs the changelog, and so must `kotlin-stdlib`
(the migration is Kotlin; a plain Liquibase CLI run needs both jars next to `travako-liquibase`, or it fails with
`NoClassDefFoundError`).

**Oracle and `schema-mode: create`:** creation is serialized between nodes with a database lock. On Oracle that needs
`EXECUTE ON SYS.DBMS_LOCK` for the database user; without it the store logs a WARN and nodes that start for the first
time at the same moment are unprotected. Production schemas belong to Liquibase with `validate`.

## Upgrading from v3

v4 is a breaking release with an upgrade path for data, not for source code. Stop every v3 node, port the job classes,
run the changelog with `travako.zone` (and `travako.table-prefix` with the underscore, if you had a prefix), start the
v4 nodes. Rolling upgrades across the major version are not supported.
The steps, the mapping of every v3 type, setting and module, and the behaviour changes are in the
[upgrade guide](docs/upgrade-v3-to-v4.md).
