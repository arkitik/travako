# A lost commit reply can leave a job RUNNING

- **Severity:** Medium if it happens
- **Status:** Unverified. From a code review of the base commit; the code was re-read, nothing was run.

## What happens

If the claim commits but both its reply and the re-read fail, the row stays `RUNNING` with no run. The node's heartbeat renews every `RUNNING` row it owns, so it is not reclaimed while the node lives.

## How to reproduce

Inject a connection failure on the commit reply and on the following read.

## Where

`travako-core/travako-core-store-exposed/src/main/kotlin/io/arkitik/travako/store/exposed/PortableWinner.kt` (`take`), `ExposedRunnerStore.kt` (`heartbeat`).

## Stack trace

None captured. This was found by reading the code and has not been reproduced.

## Suggested fix

Renew only the leases of runs the node actually holds.
