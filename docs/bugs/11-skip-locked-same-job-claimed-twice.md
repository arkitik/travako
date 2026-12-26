# Two claims by one runner may return the same job

- **Severity:** Low
- **Status:** Resolved: option removed (build passed in QC 010). The code it described (`SkipLockedWinner`) no longer exists (owner decision 2026-12-26); nothing was built or run.

## What happens

If a claim transaction fails, `recovered` re-reads the rows it had selected. Another call by the same runner that claimed them after the rollback matches the same owner and version, so both calls return them.

## How to reproduce

Fail one claim after its select while a second claim by the same runner takes the row.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/SkipLockedWinner.kt` (`win`, `recovered`, `ownRows`).

## Stack trace

None captured. This was found by reading the code and has not been reproduced.

## Suggested fix

Make calls of one store take turns, as `PortableWinner` does.
