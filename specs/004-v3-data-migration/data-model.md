# Data Model: v3 Data Migration

Source of truth for fields: v3 tables from the v3 Exposed definitions of the tags v3.0.3 and v2.4.5 (research R2) and v4 tables from
`docs/design/v4-design.md` section 9 (not restated here; see 9.1 and 9.2). `P` is the optional table prefix
(`travako.table-prefix`), applied to v3 names (read) and v4 names (written) as it is; v3 adds an underscore to its prefix, so `app` is `app_` here.

## Entities

- **V3Job** (read): a row of `P`travako_job_instance joined with `P`travako_server (the cluster: `server_key`; or the job table's own `server_key` column) and with its rows in `P`travako_job_instance_param.
- **V4Job** (written): a row of `P`travako_job (design 9.1). `P`travako_runner is created empty (design 9.2).
- **MigrationReport**: counts and per-job lines; not stored in the database (research R9).

## Field mapping (V3Job to V4Job)

| V4 column (`travako_job`) | From v3 | Rule |
|---------------------------|---------|------|
| `id` | `server_key` + `job_key` | `UUID.nameUUIDFromBytes("<server_key>/<job_key>")` (research R4) |
| `cluster_name` | `server_key` | as is; at most 100 chars, else skip (`cluster too long`) |
| `job_key` | `job_key` | as is; at most 190 chars, else skip (`key too long`) |
| `handler` | `job_class_name` | `class:` + value; at most 190 chars, else skip (`handler too long`) |
| `schedule_type` | `job_trigger_type`, `single_run` | `single_run` true: `ONCE`; else `CRON`->`CRON`, `DURATION`->`FIXED_DELAY` (decision D8: v3 ran intervals with a fixed delay); other: skip (`unknown trigger type`) |
| `schedule_expr` | `job_trigger`, `next_execution_time` | CRON: copied. FIXED_DELAY: ISO-8601 of `<n>ms`. ONCE: ISO-8601 instant (UTC) of `next_execution_time` through the zone, or run start when null |
| `schedule_zone` | zone parameter | CRON only (the zone id); null otherwise |
| `initial_delay_ms` | none | `0` for FIXED_DELAY; null for CRON and ONCE |
| `status` | `job_status` | table below |
| `pause_requested` | none | 0 |
| `next_fire_at` | `next_execution_time`, `job_status` | table below; epoch ms UTC |
| `last_fire_at` | `last_running_time` | through the zone to epoch ms; null when null |
| `owner`, `lease_until`, `last_error`, `timeout_ms` | none | null |
| `version`, `attempt` | none | 0 |
| `max_attempts`, `backoff_ms`, `misfire_policy` | none | 1, 30000, `FIRE_NOW` (JobSpec defaults) |
| `params` | param rows | flat JSON object of strings; NULL value becomes `""`; at most 65,535 bytes UTF-8, else skip (`params too large`) |
| `created_at`, `updated_at` | v3 creation date | through the zone to epoch ms; run start when null |

## State map (FR-005)

| v3 `job_status` | v4 `status` | `next_fire_at` | Report |
|-----------------|-------------|----------------|--------|
| `WAITING` | `WAITING` | `next_execution_time` through the zone; null means run start | no |
| `DOWN` | `WAITING` | same | state-changed |
| `RUNNING` | `WAITING` | run start ("due now"; all v3 nodes are stopped) | state-changed |
| `DONE` | `DONE` | null | no |
| anything else | not migrated | | skipped (`unknown status`) |

A `ONCE` job that was `RUNNING` is `WAITING` and due now (spec edge case). A `DONE` `ONCE` job stays `DONE`.

## Time conversion

`next_execution_time`, `last_running_time` and the creation date are local date-times of the v3 JVM zone. Conversion:
`ZonedDateTime.ofLocal(local, zone, null).toInstant()`. DST gap: the time moves forward by the gap length. DST overlap:
the earlier offset. "Run start" is one `Instant` read once when the changeset starts, so every row of a run shares it.

## Report entities

- **Counts**: `found`, `migrated`, `skipped`, `stateChanged`, `alreadyPresent` (a subset of skipped).
- **Skip line**: `cluster`, `key`, `reason` (fixed list in the report contract), and the offending field when it applies.
- **State line**: `cluster`, `key`, `from`, `to`.

## Idempotence invariant

For a fixed v3 database and parameters, after any number of successful runs, `P`travako_job holds exactly one row per
migratable `(server_key, job_key)`, equal to the first run's rows. A failed run leaves a subset of those rows and no
other row.
