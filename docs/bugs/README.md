# Open bugs (2026-12-26)

One file per finding. Only bug 02 has a captured stack trace.

| # | Bug | Severity | State |
|---|---|---|---|
| [01](01-rescheduled-job-completed-by-old-run.md) | A re-created job is marked done by the old run | High | Ignored by owner |
| [02](02-mysql-skip-locked-deadlock.md) | MySQL: skip-locked claims deadlock | High for `skip-locked` users; see 16 for the default claim | Resolved: option removed (build passed in QC 010) |
| [03](03-mysql-skip-locked-blocks-other-nodes.md) | MySQL: one open claim leaves other callers with nothing | Medium (`skip-locked` only) | Resolved: option removed (build passed in QC 010) |
| [04](04-weekday-cron-single-sunday.md) | Migration: a single Sunday with a step runs on the wrong days | High | Ignored by owner |
| [05](05-huge-backoff-tight-retry-loop.md) | A very large backoff makes a failing job run in a tight loop | Medium | Open |
| [06](06-workers-active-overcount.md) | `travako.workers.active` can over-count | Low (metric only) | Open |
| [07](07-upgrade-guide-stepped-weekdays.md) | Upgrade guide is wrong for stepped weekday ranges | Low (documentation) | Ignored by owner |
| [08](08-drop-v3-oracle-column-grant.md) | `drop-v3` on Oracle misses a column-level foreign key grant | Low (opt-in clean-up) | Open |
| [09](09-drop-v3-same-table-name-other-schema.md) | `drop-v3` mistakes another schema's table for its own | Low (opt-in clean-up) | Open |
| [10](10-db-clock-frozen-after-correction.md) | Store clock freezes after the database clock is set back | Medium if it happens | Unverified |
| [11](11-skip-locked-same-job-claimed-twice.md) | Two claims by one runner may return the same job | Low | Resolved: option removed (build passed in QC 010) |
| [12](12-lost-commit-reply-leaves-job-running.md) | A lost commit reply can leave a job RUNNING | Medium if it happens | Unverified |
| [13](13-concurrent-repair-overwrites-row.md) | Concurrent repair may overwrite an already repaired row | Low | Unverified |
| [14](14-postgresqlng-not-supported.md) | pgjdbc-ng driver is not recognised | Low | Unverified |
| [15](15-sample-compose-database-mismatch.md) | Sample: docker-compose does not match application.yml | Low (sample only) | Fixed |
| [16](16-mysql-default-claim-deadlock.md) | MySQL: claim, complete and heartbeat deadlock | High on MySQL | Fixed |

## Not filed as bugs

- Idle database load is 42 statements per node per minute against a target of about 24.
- With the `TRAVAKO_TEST_*` variables set, tests drop every table in that database; nothing checks it is a test database.
- The project version is still `v3.0.3`, so a local install of v4 can overwrite v3 artifacts.
