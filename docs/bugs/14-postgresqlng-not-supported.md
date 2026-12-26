# pgjdbc-ng driver is not recognised

- **Severity:** Low
- **Status:** Unverified. From a code review of the base commit; the code was re-read, nothing was run.

## What happens

The dialect name `PostgreSQLNG` matches no entry, so the store would refuse to start with that driver.

## How to reproduce

Start the store with a pgjdbc-ng `DataSource`.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/DatabaseTime.kt` (`timeSql`).

## Stack trace

None captured. By the code, a `StoreFailure` beginning `the database 'postgresqlng' has no known way to read its time` is expected.

## Suggested fix

Add `postgresqlng` to the PostgreSQL branch.
