# Travako 4.0.0 release notes (draft)

> Draft. Nothing here is released; the version has not been changed. The measured values are QC's runs of
> `benchmarks/travako-benchmarks` (Apple Silicon Mac, H2 and PostgreSQL 16). A benchmark report document has not been
> written yet. Where a target was missed, the table says so.

Travako 4.0 is a rewrite of the scheduler core: a framework-free engine, a database store on Exposed, a Spring Boot
starter, and a Liquibase migration from v3. The upgrade steps are in [upgrade-v3-to-v4.md](upgrade-v3-to-v4.md).

## Behavior changes

- **Cron time zone.** Cron expressions default to UTC rather than the JVM zone. Set the zone explicitly to keep a local
  schedule.
- **Cron when the clocks go back.** A job that runs every hour or more often also runs in the repeated hour, as in v3. A
  job at a fixed time in that hour runs once, where v3 could run it twice.
- **Missed fires are coalesced.** After downtime a job fires once (`FireNow`) instead of replaying every missed fire.
- **One-time jobs stop.** A one-time job now stops after `maxAttempts` instead of retrying forever.
- **No overlap.** A job cannot run twice at the same time, on one node or across nodes.
- **Names are exact on MySQL and MariaDB.** `Report` and `report` (also `e` and `é`, `a` and `a `) are now different
  jobs, clusters and runner ids, as on the other databases. The Liquibase changelog changes the column collations.
  Tables made by `schema-mode: create` with an earlier v4 build keep the old collation (`validate` does not check it);
  change them once, adding your table prefix (on MariaDB use `utf8mb4_nopad_bin`):

  ```sql
  ALTER TABLE travako_job
      MODIFY cluster_name VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
      MODIFY job_key VARCHAR(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
      MODIFY handler VARCHAR(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
      MODIFY owner VARCHAR(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NULL;
  ALTER TABLE travako_runner
      MODIFY cluster_name VARCHAR(100) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
      MODIFY runner_id VARCHAR(190) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL;
  ```
- **Whole milliseconds.** `timeout`, `backoff` and `initialDelay` are stored in milliseconds, so finer values are now
  rejected with `InvalidJobSpec` (before, a timeout under 1 ms was stored as 0 and the job could not be read).
- **`class-handlers.negative-cache` must be positive.** Zero made a node claim and release an unknown job without pause.
- **Misfires.** `TravakoListener.onMisfire` reports a late `FireNow` run, and `travako.jobs.misfires` counts it. A fire
  that runs again after a crash or shutdown is no longer counted.
- **Spring triggers.** Only cron and periodic `Trigger` types are supported; other types never worked in v3.
- **Repeat intervals.** v3 ran a `<millis>ms` interval with a fixed delay (it built `PeriodicTrigger` without fixed
  rate). The migration therefore writes `FIXED_DELAY`, so a job runs one period after its previous run ended, as before.
  Use `Schedule.FixedRate` only for a deliberate rate.
- **Cron syntax.** Numbers, ranges, lists, steps, names and `?` are supported. The Spring 6.1 extensions (`L`, `W`, `#`,
  macros such as `@daily`) are not supported in 4.0.

## Modules

- **Custom stores honour `JobFilter.dueBefore` and `JobFilter.excludeHandlers`**, and apply `limit` after them. The
  overdue warning and the orphan gauge use them, so they also see a job behind 1,000 healthy ones.
- **`CompletedJob` in `travako-core-store` gives the row after a `complete`.** Custom stores can use it instead of
  writing the rules again.
- **Custom stores accept any error text** in `complete`, also one with a NUL character, which PostgreSQL cannot store.
- **Custom stores pause on release.** `reclaimExpired`, `deregisterRunner` and `registerRunner` put a job with a pause
  request to `PAUSED`, not `WAITING`, so a pause is no longer lost when the node that runs the job stops or crashes.
- **Custom stores add `JobStore.updateSchedule` and `JobStore.updateParams`.** `reschedule` and `updateParams` of the API
  use them, so they no longer overwrite a change made on another node at the same time or bring back a cancelled job.
- **Custom stores honour `NewJob.keepParams`** (leave the params of an existing row alone), so that a start-up sync
  cannot overwrite params changed through the API while it runs.
- **`RunnerStore.heartbeat` returns `Boolean`**: `false` if the store does not know the runner. `HeartbeatResult` is gone.
- **Two more contract tests for custom stores.** Trigger, pause, resume and an update of a job that is not running raise
  its version by one; `registerRunner` of an id without a runner row leaves the jobs of that id alone. `InMemoryStore`
  now does both, like the database store.
- **Custom stores add `RunnerStore.runningOf`.** It returns key, version and `createdAt` of a runner's RUNNING jobs in
  one read; the engine uses it instead of one `find` per running job.
- **Five engine loops.** Lease checks, reclaim and outcome retries run on their own thread (one more per node), so a slow
  database read no longer delays the heartbeat.
- **`InMemoryStore` has its own module.** `travako-core-store-memory` (package `io.arkitik.travako.store.memory`) now holds
  `InMemoryStore`; `travako-core-tck` no longer ships it. Change the import from `io.arkitik.travako.store.tck.InMemoryStore`
  and add the new dependency (test scope for tests). A custom store only needs `travako-core-tck` at test scope.

## Migration (Liquibase)

- The v3 data is migrated by `travako-liquibase`. It reads the v3 tables **as released** (v2.4.5 and v3.0.3: the
  cluster is in `travako_server`, jobs point to it by `server_uuid`). It **never alters a v3 table**; no preparation
  step is needed.
- The migration needs the parameter `travako.zone` when v3 job rows exist.
- **Weekday fields** that Spring and v4 read differently are written as the exact days Spring runs on, with Sunday as
  `7`: ranges ending in or starting at Sunday (`SAT-SUN` becomes `6,7`, `7-TUE` becomes `1,2,7`), and steps (`*/2` is
  Monday, Wednesday, Friday and Sunday in Spring, so it becomes `1,3,5,7`; v4 would count from Sunday). Plain fields
  (`MON-FRI`, `SUN`, `*`, lists of days) stay as they are, and Quartz syntax (`L`, `#`) is reported, not changed. The
  report has a `WARN` note for each rewritten job. The days are those v3 ran on (Spring 6.2.8 and 7.0.6): `7-7`, `7-SUN` and
  `SUN-SUN` (also with a step or in a list) ran on every day in v3, so they are written as the days v3 ran them, not
  as Sunday only. See the upgrade guide.
- **Proxied beans.** v3 stored the class name of the bean, which for a proxied bean ends in `$$SpringCGLIB$$0`. The
  migration stores the class without that suffix, so the starter finds the job bean. A JDK proxy (`$ProxyNN`) cannot be
  created from its name: the job is migrated and a `WARN` note asks you to set its handler by hand.
- **Thread pool.** v3 `arkitik.travako.config.runner.thread-pool.pool-size` is `arkitik.travako.workers` in v4; set it,
  or the default (10) applies. `thread-pool.prefix` has no counterpart.
- **Table prefix:** v3 put an underscore after its prefix (`app` made `app_travako_job_instance`). Use `app_` in
  `travako.table-prefix` and in `arkitik.travako.store.exposed.table-prefix`. When a zone or a prefix is set and no v3 job
  table of that name exists, the run stops and names the tables it looked for (`travako.new-install=true` skips this for a
  new install).
- Removing the v3 tables is opt-in: set `travako.drop-v3=true`. It drops the seven v3 tables (referencing tables first,
  as MySQL needs, and without cascading). The foreign-key guard runs in the run that drops, also when the migration was
  an earlier run: if a table of yours references a v3 table it stops, names it, and drops and removes nothing. The module
  tests prove this on H2, PostgreSQL, MySQL and Oracle for a foreign key in the same schema (the whole v3 set drops on
  all four when there is none). A foreign key from another schema is looked for on Oracle through `ALL_CONSTRAINTS` and
  the REFERENCES grants (a schema that holds the grant is reported even without a key, and blocks the drop); the module
  tests do not cover a second schema, so treat that part as best effort: if a key is missed, the database refuses that
  drop and the run fails there (tables dropped before it stay dropped). A run without the parameter keeps the v3 tables,
  so a rollback is possible.
- The migration report is also published when a run fails part-way (`PARTIAL` line).
- **Parameters:** `travako.zone`, `travako.batch-size`, `travako.report-file` and `travako.drop-v3` are not part of the
  recorded checksums; the application may keep including the changelog without them. A v3 job table under another
  prefix than the one given stops the run, also with `travako.new-install=true`.
- **Re-running:** once the migration change set is recorded in `DATABASECHANGELOG`, running the changelog again does
  nothing (the change set is not `runAlways`), and a later run with other or no parameters passes Liquibase validation.
  Only the two drop guards run every time. A run that failed part-way is not recorded, so running it again adds only
  the jobs that are missing, by cluster and key, and leaves existing v4 jobs as they are. To add skipped jobs after a
  finished migration, create them with `Travako.schedule`, or fix the data and delete the `v4.0.0-migrate-v3-jobs` row
  of `DATABASECHANGELOG` before running again.

## Footprint and measured behaviour (design section 13)

| Measure                                   | v3                | v4 target                    | Measured (QC)                                   | Result |
|-------------------------------------------|-------------------|------------------------------|-------------------------------------------------|--------|
| Jars / POMs                               | 65 POMs           | 7 jars                       | 7 jars, 2 aggregator POMs and the root           | met    |
| Main Kotlin lines                         | about 9,300       | about 3,000                  | `footprint.sh` prints 5,307 without the test kit and 6,317 with it | **missed** |
| Core dependencies                         | -                 | kotlin-stdlib, slf4j-api     | `travako-protocol`, `travako-core-store`, kotlin-stdlib, slf4j-api | met (two small own modules) |
| Idle statements per node per minute       | about 35-40       | about 24                     | 42 with a handler registered (35 with none), on H2 and PostgreSQL | **missed** |
| Winning claim + completion writes per fire | -                | about 2                      | 1.9 (H2 and PostgreSQL)                          | met    |
| Lost claim attempts per fire (contention) | -                 | allowed, no number           | 0.0 (H2), 0.8 to 0.9 (PostgreSQL), three nodes; the total is the sum | informational |
| Change latency across nodes               | -                 | up to `poll.max-interval` 5 s | p95 4.5 s, max 4.9-5.0 s                         | met at p95 |
| Crashed-node recovery                     | -                 | at most 40 s                 | 30.1-30.2 s                                      | met    |
| Threads added by one node                 | -                 | 2 + workers                  | 3 (measured before the lease sweep added one)    | recheck |
| Migration of 100,000 jobs                 | -                 | -                            | H2 35 s, PostgreSQL 86 s, MySQL 16 s, Oracle 8 s (Testcontainers) | -      |

**Performance statement.** Idle database traffic is **above** the design target: a v4 node with a handler registered
issues about 42 statements a minute (12 clock reads, 12 candidate SELECTs, 12 UPDATEs that reclaim expired leases, 6
runner UPDATEs), which is not lower than v3's 35-40. The code size is also above the target. The engine and the targets
are unchanged in this draft; whether to change the engine or the design targets is an open owner decision (D6).

## Known limits

- **Oracle:** `SchemaMode.CREATE` does not need the `DBMS_LOCK` grant: the schema is created either way. The grant is
  what serializes concurrent first starts; without it the store logs a warning and nodes that start for the first time
  at the same moment are unprotected. Production schemas belong to the Liquibase changelog.
- **No JPA store.** The only store is the Exposed one (H2, PostgreSQL, MySQL, Oracle are tested).
- **MariaDB** is supported, but no test runs on a MariaDB server; **SQL Server** is untested.
- **Rolling upgrade is not supported.** Stop all v3 nodes before starting a v4 node.
- **Metrics:** `travako.poll.claimed` and `travako.workers.queue` are not built; the misfire and active-worker metrics
  are approximate.
- **Unpooled data sources:** a claim failed on H2 and Oracle when the `DataSource` does not pool, because the `params`
  CLOB was read after the connection closed. The store now reads it inside the transaction; the fix is in the tree (not committed)
  and passes on four databases in QC's spec 004 round 2 run.
- **Prototype `Job` beans** are skipped by the starter, with a warning.
- **Benchmarks** cover H2 and PostgreSQL only; MySQL and Oracle are not in the harness.
- **Starter:** see the starter README for the properties and limits it documents.
