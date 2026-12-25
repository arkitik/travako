# Quickstart: validating the Spring Boot starter

**Spec**: [spec.md](./spec.md) | **Contract**: [contracts/starter-api.md](./contracts/starter-api.md)

> **Status: NOT RUN.** The steps below were written without running a build. Travako-QC runs them; this notice is
> removed when they pass.

## Prerequisites

JDK 21, Maven 3.9, network for the first build (Spring Boot 4.0.5, Micrometer, the Spring Boot Maven plugin are not in
every local repository). Docker only for the sample (PostgreSQL) and for the existing container tests of the store.

## 1. The starter's own tests

```bash
mvn -pl travako-starter/travako-starter-spring -am verify
```

Expected: success with detekt, Enforcer and ArchUnit. `ApplicationContextRunner` tests cover US1 to US4 and every
requirement in [tasks.md](./tasks.md); `SpringBootEndToEndTest` starts a real application on H2, runs a job and stops.

## 2. One dependency and one setting (SC-001)

```xml
<dependency>
  <groupId>io.arkitik.travako</groupId>
  <artifactId>travako-starter-spring</artifactId>
  <version>${travako.version}</version>
</dependency>
```

```yaml
arkitik.travako.cluster: billing
```

With a `DataSource` and the tables created by `travako-liquibase` (or `store.exposed.schema-mode: create` for a
prototype), the application logs `Travako runner ... started in cluster billing`.

## 3. Declare a job (US2)

A `Job` bean and a `JobSpec` bean (or a `List<JobSpec>` / `Set<JobSpec>` bean), as in [contracts/starter-api.md](./contracts/starter-api.md); the job runs on its
schedule. `sync` is `declared-wins`, `create-only` or `off`.

## 4. Settings and errors (US3, SC-002)

Remove `cluster`: the application fails with `Property: arkitik.travako.cluster`. Set `lease: 20s` with the default
`heartbeat: 10s`: it fails and explains the three-heartbeat rule.

Spring waits `spring.lifecycle.timeout-per-shutdown-phase` (default 30 s) for the scheduler to stop. Keep it at least
as large as `arkitik.travako.shutdown-timeout` plus a few seconds, or the starter logs a warning at start.

## 5. Metrics (US4, SC-005)

With `spring-boot-starter-actuator` or any `MeterRegistry` bean, `travako.jobs.executions` and the other metrics of the
contract appear; without Micrometer the application starts normally.

## 6. The sample, three instances (US5, SC-003)

The sample is **not in the root build**. Install the starter first (`mvn -pl travako-starter/travako-starter-spring -am
install -DskipTests`), then follow `samples/travako-sample-spring/README.md`: build it with
`mvn -f samples/travako-sample-spring/pom.xml package`, start PostgreSQL, start the three nodes (schema-mode `create`;
the store serializes the creation, so they may start together), stop one with `kill -9`, and
see its jobs run elsewhere within 40 seconds. NOT RUN by the author.
