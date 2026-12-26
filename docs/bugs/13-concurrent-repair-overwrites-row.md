# Concurrent repair may overwrite an already repaired row

- **Severity:** Low
- **Status:** Unverified. From a code review of the base commit; the code was re-read, nothing was run.

## What happens

The repair update matches on status, not version, so a second node can overwrite the repaired definition, even when the conflict rule says to keep it.

## How to reproduce

Two nodes repair the same damaged row with different specs.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/JobRepairs.kt` (`rewrite`).

## Stack trace

None captured. This was found by reading the code and has not been reproduced.

## Suggested fix

Fence the update on the version read.
