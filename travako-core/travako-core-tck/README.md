# travako-core-tck

The Travako store contract suite: JUnit 5 test classes that check a `TravakoStore` against every rule of
[contracts/store-spi.md](../../specs/001-scheduler-engine/contracts/store-spi.md), plus `MutableClock` and the fixtures.
The reference in-memory store is a separate module, [travako-core-store-memory](../travako-core-store-memory/README.md); this
module uses it at test scope for its own self-tests and does not ship it.

## Test a custom store

One dependency (JUnit 5 comes with it) and one test class.

```xml
<dependency>
    <groupId>io.arkitik.travako</groupId>
    <artifactId>travako-core-tck</artifactId>
    <version>${travako.version}</version>
    <scope>test</scope>
</dependency>
```

```kotlin
class MyStoreTest : TravakoStoreContract() {
    override fun newStore(clock: MutableClock): TravakoStore = MyStore(/* ... */)
}
```

- `newStore` is called before every test and must return an empty store.
- The store must read time from the given `MutableClock` (its `now()` is the single clock, rule 9). The in-memory store
  takes a `java.time.Clock`; a database store maps "advance" to a time offset that its `now()` applies.
- `TravakoStoreContract` runs every per-role contract. A store that implements only some roles may extend only those
  contracts: `StoreContract` is the base, and `ClaimStoreContract`, `ClaimFilterContract`, `CompleteContract`, `InterruptedContract`, `RescheduleContract`,
  `ClaimRaceContract`, `JobStoreContract`, `JobSpecUpdateContract`, `JobStateContract`, `RecreatedJobContract`, `RunnerStoreContract` and
  `MaintenanceStoreContract` each
  cover one role.
- A store whose instances are separate objects over one backing (a database) overrides `callerStores`, so the claim
  race runs across several instances. A store extending `TravakoStoreContract` overrides
  `TravakoStoreContract.callerStores`, not `ClaimRaceContract.callerStores`; a store extending `ClaimRaceContract`
  directly overrides `ClaimRaceContract.callerStores`.

## A database store as the example

`travako-core-store-exposed` runs this suite on H2 and, through Testcontainers, on PostgreSQL, MySQL and Oracle. Its
`ContainerStoreContractTest` is a short model: `newStore` empties the tables and returns a store over a pooled
`DataSource`; `callerStores` returns several store objects over the same database, so the race has real callers.
The race repeats with `-Dtravako.race.rounds=100` (the default is 3 rounds).

## What the suite catches

`ContractSuiteDetectsFaultTest` wraps `InMemoryStore` with a claim that can be won twice and asserts that
`ClaimRaceContract` fails against it.

## Build a store from role classes

`TravakoStore` has no methods of its own, so a store can be composed with Kotlin delegation, one class per role
(`StoreClock`, `RunnerStore`, `MaintenanceStore`, `JobStore`, `ClaimStore`). The `CompositeStoreTest` in
`travako-engine` shows the engine running on such a store.

## Release notes

- A schedule changed while the job runs now sets the row's `next_fire_at`, which `complete` keeps
  (`RescheduleContract`), and `MaintenanceStore.purge` takes the job keys it must not delete. Third-party stores must
  handle both.
- `Outcome` has a new value, `Interrupted`, for a run that was cut short and must run again, and `lastFireAt` now also
  records a started fire that was interrupted, reclaimed or released with its runner, so the misfire policy does not
  skip it (`InterruptedContract`). Third-party stores must handle both.
- `OnConflict` has a new value, `UPDATE_SPEC`. A store (or any code) that uses an exhaustive `when` over `OnConflict`
  no longer compiles until it handles the new value, so third-party stores must be updated. `UPDATE_SPEC` replaces
  only the spec of an existing job and does nothing for an unknown key (`JobSpecUpdateContract`).
- A retry claim's `scheduledAt` is now the fire time of the first try (`CompleteContract`); a store that returned the
  retry time must change.
