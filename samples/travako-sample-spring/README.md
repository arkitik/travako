# Travako Spring Boot sample

A tiny Boot application on PostgreSQL with `heartbeat-log` (every 5 s), `cleanup` (every minute) and 100 generated jobs
(`batch-001` to `batch-100`, each every minute). It is **not
part of the root build** (CI never builds it) and is never published; it builds against the starter you install
locally.

NOT RUN by the author; QC runs this guide (spec 003 quickstart).

## Build

The starter has to be installed first, then the sample is built on its own:

```bash
mvn -pl travako-starter/travako-starter-spring -am install -DskipTests
mvn -f samples/travako-sample-spring/pom.xml package -DskipTests
```

This gives `samples/travako-sample-spring/target/travako-sample-spring.jar` (the repackaged, runnable jar).

## Run three instances

The sample runs with `schema-mode: create`, so the first start creates the tables. The three nodes may start at the
same time: the store serializes the creation with a database lock (PostgreSQL advisory lock) and the later nodes find the
tables (on PostgreSQL; on Oracle this needs `EXECUTE ON SYS.DBMS_LOCK`, otherwise the store logs a WARN and concurrent
first starts are unprotected). For production use the Liquibase module and `schema-mode: validate`
(`TRAVAKO_SCHEMA_MODE=validate`).

```bash
export TRAVAKO_DB_PASSWORD='choose-one'      # never commit it
docker compose -f samples/travako-sample-spring/docker-compose.yml up -d

JAR=samples/travako-sample-spring/target/travako-sample-spring.jar
for n in 1 2 3; do TRAVAKO_RUNNER_ID=node-$n java -jar $JAR & done
```

Each job runs on exactly one node at a time; the log lines say which. The application has no web server, so
`spring.main.keep-alive=true` keeps the JVM running (an application with a web server does not need it).

## Take-over after a crash

`kill -9` the node that logs `heartbeat-log`. Its lease is 30 s and the heartbeat 10 s, so another node takes the
job over within about 40 s and keeps the schedule.

## Graceful stop

`kill <pid>` (SIGTERM) stops the engine in the Spring lifecycle: running jobs get `shutdown-timeout` (20 s) to finish,
then the node's claims are released. Keep `spring.lifecycle.timeout-per-shutdown-phase` (60 s here) larger than
`shutdown-timeout`; the starter warns at startup when it is not.
