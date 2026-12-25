# Contract: Exposed store

**Spec**: [../spec.md](../spec.md) | The store contract itself is `specs/001-scheduler-engine/contracts/store-spi.md`.

## Public API (`io.arkitik.travako.store.exposed`, explicit API)

```kotlin
public class ExposedStore(dataSource: DataSource, config: ExposedStoreConfig = ExposedStoreConfig()) : TravakoStore

public data class ExposedStoreConfig(
    val tablePrefix: String = "",
    val schemaMode: SchemaMode = SchemaMode.NONE,
    val claimStrategy: ClaimStrategy = ClaimStrategy.PORTABLE,
)
public enum class SchemaMode { NONE, VALIDATE, CREATE }
public enum class ClaimStrategy { PORTABLE, SKIP_LOCKED }
```

Java: `new ExposedStore(dataSource)` and `new ExposedStore(dataSource, config)` (`@JvmOverloads`). Everything else is
`internal`.

## Behaviour

| Topic            | Rule                                                                                                                                      |
|------------------|-------------------------------------------------------------------------------------------------------------------------------------------|
| Construction     | Validates the prefix (`IllegalArgumentException`), then applies the schema mode; schema failures are `StoreFailure` with a message naming the table or column.               |
| Schema `NONE`    | Changes nothing.                                                                                                                          |
| Schema `VALIDATE`| Checks both tables and every column; fails at construction listing each missing table or column by name.                                 |
| Schema `CREATE`  | Creates missing tables and indexes, then runs the validate pass (tests, prototypes). Safe when nodes start at once: creation is serialized by a database lock (PostgreSQL `pg_advisory_xact_lock`, MySQL/MariaDB `GET_LOCK`, Oracle `DBMS_LOCK` (a lock named after the schema, from `ALLOCATE_UNIQUE`) when the user may execute it, an in-JVM lock for H2); a node that cannot get it within 30 s fails with a `StoreFailure`; nothing is retried. Another database: no lock, create once. **Oracle without `EXECUTE` on `SYS.DBMS_LOCK`** (accepted, owner decision 6): creation goes on without a lock and the store logs one WARN per start that names the store, the database and user and the reason and says concurrent first starts are unprotected; grant `EXECUTE ON SYS.DBMS_LOCK`, or create the schema once (Liquibase, or one node). PostgreSQL uses a 64-bit key from the lock name (SHA-256), so schemas and application locks do not collide. |
| Claim `SKIP_LOCKED` | Fails at construction with a `StoreFailure` on a database without `SKIP LOCKED` (not PostgreSQL, MySQL 8+, MariaDB 10.6+, Oracle; H2 is rejected). One transaction selects the due jobs `FOR UPDATE SKIP LOCKED` and updates them.                           |
| Atomicity        | Each store method runs in its own short transaction; none spans a job run; claim and complete are conditional writes fenced by `version`. |
| Clock            | `now()` and every stored time come from the database clock (cached one second); a wrong node clock changes nothing.                      |
| Errors           | A broken connection surfaces as `StoreFailure`; a claim either wins a row fully or leaves it untouched.                                  |
| Limits           | params text 65,535 bytes in UTF-8 (write rejected with `InvalidJobSpec`), error text trimmed to 1000 characters.                                          |

## Contract suite use (SC-006)

`ExposedStoreContractTest : TravakoStoreContract` supplies `newStore(clock)` (an empty store whose time source is the
given `MutableClock`) and overrides `callerStores` to return several `ExposedStore` instances over one `DataSource`.
Third parties follow the same two steps, documented in the `travako-core-tck` README.

## Database versions and limits

| Database   | Portable claim | `SKIP_LOCKED`                              | Notes                                                                   |
|------------|----------------|--------------------------------------------|-------------------------------------------------------------------------|
| H2         | yes            | rejected at start                          | tests only                                                              |
| PostgreSQL | yes (16 tested)| yes                                        |                                                                         |
| MySQL      | yes (8.4 tested)| 8.0+; older fails at start               |                                                                         |
| Oracle     | yes (23ai Free tested) | 23ai or newer; older fails at start (ORA-02014 on `FOR UPDATE` with a row limit) | identifiers of 30+ characters (a prefix over 12 characters) need 12.2 or newer |

SQL Server: the clock query exists (`DATEDIFF_BIG`) but SQL Server is untested; MariaDB is untested too. A database with no known time query is refused at start with a `StoreFailure`.

Times are stored as epoch milliseconds (sub-millisecond truncated). The store never uses the JVM or session zone.

## Failures and damaged rows

- **The store never retries.** Each call runs once; any database failure is one `StoreFailure`. The engine loops try
  again on their next beat. After a failed claim update the claim re-reads its own candidate rows (not a retry) to see
  whether the update committed; only a row RUNNING for this runner at the version after the one read is returned.
- **Declaring a job whose row cannot be read** (`upsertJob`): RUNNING and PAUSED rows keep status, owner, lease and
  version and only their spec columns are rewritten, with every `OnConflict` mode; WAITING, DONE and FAILED rows are
  rewritten as a new WAITING job by `UPDATE` and `KEEP`, spec only by `UPDATE_SPEC`. The row leaves the quarantine.
- **A row whose `status` holds an unknown value** cannot be repaired by any upsert mode: every `upsertJob` (`UPDATE`,
  `KEEP`, `UPDATE_SPEC`) throws a `StoreFailure` naming the job, and the state, owner, lease and version of the row are
  not changed. An operator must fix the row by hand.
