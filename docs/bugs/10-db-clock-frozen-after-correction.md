# Store clock freezes after the database clock is set back

- **Severity:** Medium if it happens
- **Status:** Resolved. Reproduced with a fake clock: a node that was up before the correction reclaimed a job whose
  lease had just begun, so two nodes could run it at the same time.

## What happens

`now()` never goes backwards, so after a backward correction it stays frozen until the database catches up. A node that is ahead may then treat live leases as expired.

## How to reproduce

Use a fake `read` that returns an earlier time after a later one.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/DbClock.kt` (`now`).

## Fix

A difference under one second is still held, so that the measuring error of a refresh does not make time run backwards.
More than that is a correction: `DbClock` follows it and logs a WARN. The same rule repairs a clock that one slow answer
put ahead (by half of the wait) at the next read; before, it stayed ahead until the database caught up.

Next fires do not repeat: they are computed from the later of the planned time and `now()`.

Tests: `DbClockTest`, `ClockCorrectionScenarios`.
