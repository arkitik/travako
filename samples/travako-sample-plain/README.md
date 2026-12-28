# Travako sample without Spring

Three `main` functions that build a scheduler node by hand: `ExposedMainKt` with a HikariCP pool and `ExposedStore` on
PostgreSQL, `InMemoryMainKt` with `InMemoryStore` and no database, and
`ClusterMainKt` (see below). The first two have one declared job (`heartbeat-log`, every 5 s) and one registered at runtime (`report-42`,
once, 10 s after start). Not part of the root build and never published.

## Run

From the repository root:

```bash
docker compose -f samples/travako-sample-spring/docker-compose.yml up -d    # the same PostgreSQL as the Spring sample

mvn -pl travako-engine,travako-core/travako-core-store-exposed,travako-core/travako-core-store-memory -am install -DskipTests
mvn -f samples/travako-sample-plain/pom.xml package

java -jar samples/travako-sample-plain/target/travako-sample-plain.jar
```

Start it in a second terminal to see two nodes share the jobs. Ctrl+C stops a node and hands its running jobs back.

The connection is `TRAVAKO_DB_URL`, `TRAVAKO_DB_USER` and `TRAVAKO_DB_PASSWORD`; the defaults match the compose file.

## Run in memory

No database needed. Jobs are lost when the process stops, and two processes do not share them.

```bash
java -cp samples/travako-sample-plain/target/travako-sample-plain.jar io.arkitik.travako.sample.plain.memory.InMemoryMainKt
```

## Two nodes, retries and take-over

Two nodes of one cluster in one JVM on a shared in-memory store, for 40 seconds (or the number of seconds you pass).

```bash
java -cp samples/travako-sample-plain/target/travako-sample-plain.jar io.arkitik.travako.sample.plain.cluster.ClusterMainKt
```

| Job | What it shows |
| --- | --- |
| `every-2s`, `cron-5s` | every due moment runs on exactly one of the two nodes |
| `flaky-report` | fails twice, succeeds on try 3 (`maxAttempts=3`, 1 s backoff); same `idempotencyKey` on all tries |
| `slow-sync` | needs 5 s, allowed 1 s: interrupted, `isCancelled` set, counted as a failure |
| `countdown-3` | each run schedules the next one-shot job until the counter reaches zero |
| `one-shot` | `Schedule.once`, ends `DONE`, carries a parameter |

Halfway through, `node-a` is closed gracefully and `node-b` carries on alone. At the end the job states and the
finished-run count per node and job are logged.
