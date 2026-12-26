# MySQL: one open claim leaves other callers with nothing

- **Severity:** Medium (`skip-locked` only)
- **Status:** Resolved: option removed (build passed in QC 010). The skip-locked claim and its setting no longer exist (owner decision 2026-12-26); nothing was built or run.

## What happens

While one claim of 7 jobs is open, a second caller gets 0 jobs, even with 1000 due.

## How to reproduce

Hold a claim between its select and its update, then claim from a second caller.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/ClaimQuery.kt` (`dueLocked`). Probably the select locks every waiting row it reads, not only those it returns (not confirmed with EXPLAIN).

## Stack trace

None. Nothing throws; the result is just wrong.

## Suggested fix

Same rework as bug 02.
