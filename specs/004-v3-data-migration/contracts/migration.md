# Contract: running the migration

## Entry point

The changelog `db/changelog/travako/travako-changelog-master.xml` in the `travako-liquibase` jar. Order:

1. `v4.0.0/00-preconditions.xml`: `ZoneAndLayoutCheck`, `onFail="HALT"`; changes nothing
2. `v4.0.0/10-create-v4-tables.xml`: `P`travako_job, `P`travako_runner and the indexes of design 9.1 (`UNIQUE
   (cluster_name, job_key)`; `(cluster_name, status, next_fire_at)`; `(cluster_name, status, lease_until)`; `(owner)`),
   each guarded by `tableExists`/`indexExists` preconditions with `onFail="MARK_RAN"` so an existing v4 schema is untouched
3. `v4.0.0/20-migrate-v3-jobs.xml`: `MigrateV3Jobs`, `runInTransaction="false"`; only when the v3 job table exists
4. `v4.0.0/90-drop-v3.xml`: only with the parameter `travako.drop-v3=true` (research R6)

## Parameters

| Parameter | Default | Meaning |
|-----------|---------|---------|
| `travako.table-prefix` | empty | prefix on v3 (read) and v4 (written) table names, used as it is; same value as `store.exposed.table-prefix`. v3 adds an underscore to its prefix (`app` gives `app_travako_job_instance`), so give `app_` |
| `travako.new-install` | empty | `true` skips the stop "zone or prefix set but no v3 job table found" (a new install with a prefix) |
| `travako.zone` | empty | zone id of the v3 JVM; required when the v3 job table has rows (R3) |
| `travako.batch-size` | 500 | jobs per batch and commit |
| `travako.report-file` | empty | when set, the report is also written there |
| `travako.drop-v3` | not defined | `true` removes the seven v3 tables after a successful migration, referencing tables first, after a foreign-key guard (research R6) |

The layout read is the released v3 (v2.4.5, v3.0.3: `server_uuid` + `travako_server`, joined) or a job table with a `server_key`
column; no v3 table is ever altered, and `replace-server-with-server-key.xml` is not referenced (research R2, R5).

## Behaviour

| Situation | Result |
|-----------|--------|
| Empty database, or v4 schema only | v4 tables created (or left as they are); migration step finds no v3 table; nothing else |
| v3 rows, zone valid | all migratable rows copied; report printed |
| v3 rows, zone empty or invalid | halt before step 3 with a message naming `travako.zone`; **no change** |
| job table with neither `server_uuid` nor `server_key` | halt: not a v3 job table |
| v3 job table exists under another prefix, none matches | halt naming what was found and the prefix to set; also with `travako.new-install=true`; nothing is recorded |
| zone or prefix set, no v3 job table in the schema | halt naming the tables looked for (and the `app_` hint); `travako.new-install=true` lets it pass |
| later run with other or no `zone`, `batch-size`, `report-file`, `drop-v3` | passes validation (the migrate change set has a parameter-independent checksum) |
| `travako.drop-v3=true` and a table of the operator references a v3 table | halt before any drop, naming it, in the run that drops (guards are `runAlways`); no foreign key is removed (no `cascadeConstraints`); Oracle: other schemas through `ALL_CONSTRAINTS` and REFERENCES grants |
| Failure part-way | the report is published too, with a `PARTIAL` line, for the committed batches |
| Failure in a batch | earlier batches stay; the changeset is not marked run; re-run completes (R4) |
| Re-run after success | changeset already recorded, nothing happens; forced re-run inserts nothing new |
| Skipped job | not written, never cut; one line in the report with the reason |

Stop all v3 nodes first; rolling upgrade across the major version is not supported (FR-011).
