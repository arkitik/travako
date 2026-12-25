# Research: Database Store and Contract Suite

**Feature**: [spec.md](./spec.md) | **Plan**: [plan.md](./plan.md) | **Design source**: `docs/design/v4-design.md`

The design already fixes the shape (two tables, conditional UPDATE claim, DB clock). This file records the decisions
that the spec left to the plan and the facts checked before coding.

## R1. Persistence library

- **Decision**: Exposed 1.6.2 (core, jdbc, java-time). **Rationale**: the design (sections 3, 6.4) and the constitution
  name it, v3 users already know it, and it needs no framework. **Alternatives**: plain JDBC (more code per dialect,
  no `SchemaUtils` for the create mode), jOOQ/JPA (heavier, not in the design).

## R2. Schema ownership

- **Decision**: Liquibase (spec 004) owns production schemas; the store offers `SchemaMode.NONE` (default), `VALIDATE`
  and `CREATE` (tests, prototypes), as the spec and design 9.4 say. Tests of this feature use `CREATE`.
  **Concurrent creation (decision 5)**: `CREATE` takes a database lock for the duration of the creation (never a retry of
  a statement), then validates; see `SchemaLock`. PostgreSQL: `SET LOCAL lock_timeout` plus `pg_advisory_xact_lock` in
  the transaction of the DDL; MySQL/MariaDB: `GET_LOCK` with a timeout, released on the same connection; Oracle:
  `DBMS_LOCK.REQUEST` on a handle from `ALLOCATE_UNIQUE(<lock name>)` with `release_on_commit` off (a lock identified by
  its name, so no hash collision with other schemas or application locks; ALLOCATE_UNIQUE commits, harmless here). With
  no `EXECUTE` on `DBMS_LOCK` the store creates without a lock and logs a WARN (decision 6); PostgreSQL uses the first
  64 bits of SHA-256 of the name as key; a failing release never masks the failure of the creation (suppressed); H2: a lock
  per database URL in the JVM. The wait is bounded (30 s) and a timeout is a `StoreFailure` naming the lock.
  **Alternatives**: plain DDL scripts shipped here (duplicates spec 004).

## R3. Database clock

- **Decision**: `DbClock` runs `SELECT CURRENT_TIMESTAMP` through Exposed (`FROM DUAL` where needed), converts it to an
  `Instant`, and caches it with a monotonic offset for one second (design 6.4). Every write takes its times from
  `DbClock.now()`; no SQL function such as `NOW()` appears in an UPDATE, so all four databases behave the same and the
  value in the row equals what the engine compared. **Test hook**: an `internal` constructor takes any `StoreClock`, so
  the contract suite can drive time with `MutableClock` (rule 9); a separate test proves the default clock follows the
  database, not the JVM (skew test, SC-004).
- **Time zone** (R3, resolved): instants are stored as `BIGINT` epoch milliseconds. Exposed's `timestamp()` and
  `datetime()` columns were tried first and failed the round trip when the JVM default zone has daylight saving: the
  two instants that share one local time swapped (H2, MySQL, PostgreSQL) and MySQL shifted a value by hours. A number
  has no zone, so every database behaves the same; `TimeZoneRoundTrip` guards this on all four databases. The database
  clock is read as an offset date-time, so no zone is involved there either.

## R4. Claim algorithm

- **Decision**: the portable three-step claim of design 6.4: select candidates (`FETCH FIRST n ROWS` through Exposed's
  `limit`), then one conditional `UPDATE ... WHERE id AND status='WAITING' AND version=:v` per candidate (rows affected 1
  means won), then read the won rows. Each statement is its own short transaction; no lock is held between them.
  A retry claim reports `scheduledAt = lastFireAt` when `attempt > 0` (store-spi rule 13).
- **skip-locked** (opt-in): on PostgreSQL, MySQL 8+, MariaDB 10.6+ and Oracle the candidates are read
  `FOR UPDATE SKIP LOCKED` inside one transaction that also performs the updates. Starting with it on another
  database fails at startup with a clear message (spec US4 scenario 2; the fail option is chosen over silent
  fall-back so a misconfiguration is seen).

## R5. Complete

- **Decision**: read the row by key, compute the new state in Kotlin (`CompletionUpdate`, the same transitions as the
  reference `CompletedJob`: retry attempt, pause request, `lastFireAt`, DONE/FAILED), and write it with
  `UPDATE ... WHERE cluster AND job_key AND owner=:o AND version=:fence AND pause_requested=:read AND updated_at=:read`.
  The status is checked in Kotlin (`RUNNING`), and the fence (owner and version) already implies it. Zero rows means
  either the claim is stale (the row is read again, is not owned any more, and the call returns `false`) or a pause
  request or other write landed between the read and the update (the row is read again and the outcome recomputed, up
  to 5 times). This is what keeps a pause requested while a run completes (rule 11): the update cannot overwrite it.
  The error text is trimmed to the column size (1000) before the write.

## R6. Upsert, spec update and unknown key

- **Decision**: `upsertJob` is find-then-write under the unique key `(cluster, job_key)`: insert when missing (a unique
  violation from a concurrent insert falls back to the update path, spec 001 edge case), conditional update otherwise
  following `OnConflict`: `UPDATE` replaces spec and, if not RUNNING, the fire time; `KEEP` returns the row;
  `UPDATE_SPEC` replaces the spec only and does nothing for an unknown key.

## R7. Parameters and schedule columns

- **Decision**: params are one flat JSON object of strings in a text/CLOB column (`ParamsJson`, a small writer and
  parser, no JSON library: the module stays dependency-light); the schedule is the four columns of design 9.1
  (`ScheduleColumns`). A damaged value raises a typed `StoreFailure` naming the job; `list` and `claimDue` skip the
  damaged row and log it, so other jobs keep running (spec edge case). Size limit: params text at most 65,535 bytes in UTF-8 (the size of a MySQL `TEXT`;
  checked on write in bytes, not characters, `InvalidJobSpec`), error text trimmed to 1000 characters.

## R8. Table prefix

- **Decision**: `ExposedStoreConfig.tablePrefix` is validated against `[A-Za-z][A-Za-z0-9_]{0,30}` at startup (anything
  else is rejected with a clear message) and applied to both tables and their index names in one place (`Tables`).

## R9. Test databases

- **Decision**: H2 in memory (PostgreSQL compatibility off, default mode) for the fast run; Testcontainers 2.0.5 for
  `postgres:16-alpine`, `mysql:8.4` and `gvenzl/oracle-free:slim-faststart`. A container test is skipped with a message
  when Docker is unavailable (`@Testcontainers(disabledWithoutDocker = true)`). Docker is available in the development
  environment; the Oracle image is large, so its first run is slow. Drivers are test-scope only. MariaDB and SQL Server
  are not in the matrix.
- **Concurrency note**: the contract's race test uses several `ExposedStore` instances (several `Database` handles are
  not needed; one pooled `DataSource`, several store objects) to mirror several nodes. A small pool (HikariCP is not
  added; tests use the driver's own `DataSource` or Testcontainers' with a tiny pool implemented by H2/PG pooling
  support) is configured per database in the test base class.

## R10. Review fixes (code review of 23b7319)

- **Clock on an unknown database**: the time query exists for H2, PostgreSQL, MySQL, MariaDB, Oracle and SQL Server
  (`DATEDIFF_BIG(MILLISECOND, ..., SYSUTCDATETIME())`; SQL Server has no container in the tests, so it is untested).
  Any other database is refused at the start with a `StoreFailure` that names it, never with an
  `IllegalStateException` on the first claim. The spec asks for no database-specific code beyond the clock; this is the
  clock.
- **MySQL clock** is `TIMESTAMPDIFF(MICROSECOND, TIMESTAMP '1970-01-01 00:00:00', UTC_TIMESTAMP(3))`. `UNIX_TIMESTAMP(NOW(3))` converts a
  zone-less local time and picks one instant in the repeated hour (verified with `SET timestamp`: it read
  `06:30Z` as `05:30Z` in `America/New_York`, and one hour off in `Europe/Berlin`).
- **The store never retries** (owner decision): Exposed's retry is off (`defaultMaxAttempts = 1`) and nothing replays a
  rolled-back transaction (SQL state class 40) either, because replaying a claim, completion, heartbeat or
  registration whose commit succeeded (lost reply) answers "lost" and leaves a job RUNNING for its runner. A failure
  surfaces once as a `StoreFailure`; the engine loops (poll, heartbeat, housekeeping, completion) try again on their
  next beat and report `onStoreError`. The claim re-reads the row of its own candidate after a failed update (a read,
  not a retry): RUNNING for this runner at the version after the one it read means the update did commit. Calls of one
  portable winner take turns, and the skip-locked claim recovers only the keys and versions it selected, never
  by time, so two claims of one runner in one millisecond cannot return one job twice.
- **No call relied on the replay except `registerRunner`**: its update (no row) and insert in one transaction made two
  nodes deadlock on MySQL (the replay hid it). They are now separate transactions (update and release; check; insert),
  so a unique-key loser looks again and gets `DuplicateRunnerId`. `find`, `heartbeat` and the other calls are idempotent
  or re-read by the loops, so a single failure only costs one beat.
- **Upsert over an unreadable row** is guarded by the status: RUNNING and PAUSED rows get their spec columns only
  (state, owner, lease and version stay, so no other node can claim a job that is running and a paused job stays
  paused); a WAITING, DONE or FAILED row is rewritten as a new waiting job by `UPDATE` and `KEEP`, and spec only by
  `UPDATE_SPEC`. The row leaves the quarantine.
- **Schema check** takes only the states of a missing table or column as "missing"; a missing grant is "could not be
  checked".
