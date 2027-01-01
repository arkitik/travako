# A very large backoff makes a failing job run in a tight loop

- **Severity:** Medium
- **Status:** Fixed (2027-01-01). The engine counts any backoff, delay, period or timeout of more than 100 years as 100
  years (`schedule/LongestWait.kt`). A huge `FixedDelay`, `FixedRate` or `initialDelay` overflowed in the same way, and a
  huge `timeout` failed every run before the handler was called. `RetryTest` and `TimeoutTest` cover it.

## What happens

With a huge `backoff` and `maxAttempts(3)`, a failing job ran 154 times in under a second.

## How to reproduce

Schedule a job that always throws, with `maxAttempts(3)` and an extremely large `backoff`.

## Where

`travako-engine/src/main/kotlin/io/arkitik/travako/engine/run/Backoff.kt` overflows. In `travako-engine/src/main/kotlin/io/arkitik/travako/engine/run/JobRunner.kt` `fallbackOutcome` fails the same way and returns `Released`, so the job is due again at once and the attempt count never moves.

## Stack trace

None captured. The overflow is caught inside `JobRunner`.

## Suggested fix

Cap the delay, or reject such a `backoff` in `JobSpec`.
