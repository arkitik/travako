# Quickstart: validating the Database Store

**Spec**: [spec.md](./spec.md) | **Contracts**: [contracts/exposed-store.md](./contracts/exposed-store.md)

## Prerequisites

JDK 21, Maven 3.9. Docker for the PostgreSQL, MySQL and Oracle runs (without it those classes fail, unless you
choose `-Dtravako.containers=skip`, see step 1; H2 always runs). The first Oracle run pulls a large image.

## 1. Whole build

```bash
mvn clean verify
```

Expected: success, detekt, Enforcer and ArchUnit included. The 48 tests of `TravakoStoreContract` run on H2
(`ExposedStoreContractTest`), PostgreSQL, MySQL and Oracle (`Exposed*ContractTest`, portable claim) and again with the
skip-locked claim on those three (`Exposed*SkipLockedContractTest`): 48 tests in each of the 7 classes. The scenario
tests (`*Scenarios`: prefix, schema modes, damaged rows, size limits, real clock in several zones, three nodes with
skewed clocks, writes between a read and a write, lost connection and lost commit reply, no retry on any failure, repair of an unreadable row by status, claims of one runner that overlap, a user without grants) run the same bodies on all four databases; `RaceWindow`, `DamagedRow` and `ConnectionLoss` also run with the skip-locked claim on
PostgreSQL, MySQL and Oracle. A few tests apply to one strategy only (a write placed between the portable claim's read and
update cannot happen when rows are locked; a failure after the first of several portable updates has no skip-locked
equivalent) and are reported as skipped for the other, with the reason.

**Without Docker** the build does not pass silently: the container classes fail with "Docker is not available".
Choose explicitly with `-Dtravako.containers=skip` (no container; each class is reported as skipped and a line
`TRAVAKO: container tests ... SKIPPED` is printed), or `-Pfast` (`-Dtravako.containers=fast`: H2 and PostgreSQL only;
MySQL and Oracle are skipped, loudly). `-Pnightly` runs all four databases and repeats the claim race 100 times.

## 2. Selected classes

```bash
# the four databases, portable claim
mvn -pl travako-core/travako-core-exposed -am test \
  -Dtest='ExposedStoreContractTest,ExposedPostgresContractTest,ExposedMysqlContractTest,ExposedOracleContractTest'
# one database, skip-locked claim
mvn -pl travako-core/travako-core-exposed -am test -Dtest='ExposedPostgresSkipLockedContractTest'
# one database, every scenario (portable and skip-locked)
mvn -pl travako-core/travako-core-exposed -am test -Dtest='Postgres*Scenarios'
```

## 3. Race and clock

`ClaimRaceContract` (8 callers, 1,000 jobs, several store instances) is part of the run above; repeat it with
`-Dtravako.race.rounds=100` for SC-002. `ThreeNodeScenarios` runs three engines on one database, two with a node clock ten minutes off, on every database: stores
agree on time, no fire is early or twice (SC-004). `ClockScenarios` proves the real database clock is right in five JVM
zones on every database.

## 4. Schema modes

`SchemaScenarios` starts the store against an empty database in `NONE`, `VALIDATE` (expects an error naming the missing
table or column) and `CREATE` (expects working jobs) modes (SC-005). `ConcurrentCreateScenarios` starts four stores at once on an empty
database (all succeed, one schema), holds the schema lock from another node (a start waits, then goes on), and times a
node out against a held lock with a clear message; the Oracle container init grants `EXECUTE ON SYS.DBMS_LOCK` to
the test user (as SYS) and creates a second user without it; `OracleFallbackScenarios` checks that this user still
creates the schema, that one WARN says the first start is unprotected, and that the granted user gets no WARN (it does
not claim that concurrent creation is safe there).

Always run with `-am`. Without it, `-pl travako-core/travako-core-exposed` takes `travako-core-tck` from the local Maven
repository, which can be stale, and then `-Dtravako.race.rounds` (read by the tck's `ClaimRaceContract`) has no effect.
