# Contract: migration report

Written to the Liquibase log (INFO for the summary, WARN per skip and per state change) and, when `travako.report-file`
is set, to that file as UTF-8 text, one record per line, in this order. A test checks the format.

```text
travako-migration-report 1
found=<n> migrated=<n> skipped=<n> state-changed=<n> already-present=<n>
SKIP cluster=<server_key> key=<job_key> reason=<reason> [field=<name>]
STATE cluster=<server_key> key=<job_key> from=<v3 status> to=<v4 status>
WARN cluster=<server_key> key=<job_key> note=<note>
```

- `found` = v3 job rows read; `found = migrated + skipped`.
- `reason` is one of: `already present`, `unknown status`, `unknown trigger type`, `bad interval`, `cluster too long`,
  `key too long`, `handler too long`, `params too large`.
- `note` is one of: `cron syntax not supported by the v4 parser` (research R8).
- Values containing spaces or `=` are percent-encoded. Lines are sorted by cluster and key, so two runs print the same
  report.
