# Store clock freezes after the database clock is set back

- **Severity:** Medium if it happens
- **Status:** Unverified. From a code review of the base commit; the code was re-read, nothing was run.

## What happens

`now()` never goes backwards, so after a backward correction it stays frozen until the database catches up. A node that is ahead may then treat live leases as expired.

## How to reproduce

Use a fake `read` that returns an earlier time after a later one.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/DbClock.kt` (`now`).

## Stack trace

None captured. This was found by reading the code and has not been reproduced.

## Suggested fix

Allow a large correction, or alarm on it.
