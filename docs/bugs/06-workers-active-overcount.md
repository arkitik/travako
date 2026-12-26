# `travako.workers.active` can over-count

- **Severity:** Low (metric only)
- **Status:** Open on two error paths. The stop/start case is fixed in the uncommitted tree.

## What happens

The gauge stays above zero with nothing running when a run ends without a listener event and its pooled thread lives on.

## How to reproduce

Either: a job throws after being cancelled and `complete` fails once. Or: the outcome cannot be computed (see bug 05).

## Where

`travako-starter/travako-starter-spring/src/main/kotlin/io/arkitik/travako/spring/RunLedger.kt` (`active`), and the `Released` path in `JobRunner.kt`.

## Stack trace

None. Nothing throws; the result is just wrong.

## Suggested fix

Have the engine report the end of every run.
