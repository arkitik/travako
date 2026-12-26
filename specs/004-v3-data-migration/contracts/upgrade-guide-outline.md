# Contract: upgrade guide `docs/upgrade-v3-to-v4.md`

Sections, in order (FR-010, FR-011, SC-004, SC-005):

1. **Before you start**: stop all v3 nodes; no rolling upgrade across the major version; back up the database.
2. **Steps**: port job classes (keep class names; `class:<FQCN>` handlers); declare `JobSpec` beans or keep schedules in
   the database; set `travako.zone` (the v3 JVM default zone) and the prefix; run the changelog; read the report; start
   v4 nodes; optionally run context `drop-v3`.
3. **API mapping**: every v3 public type, setting and module with its v4 replacement (design 15.1, extended to the full
   list of the v3 sources); a "no equivalent" column where it applies (`travako_leader`, events, ...).
4. **Settings mapping**: every v3 property (`server-key` and the rest) to the v4 key or "removed".
5. **What the migration does**: the field and state maps (data-model.md), time conversion with DST, the report.
6. **Behaviour changes**: design 15.4 verbatim, plus "cron zone is now explicit".
7. **Measured time**: the 100,000-job figure with the machine and database (SC-003).
8. **Troubleshooting**: refusal without a zone, no v3 table found (the `app_` prefix), not a v3 job table, skipped jobs by reason (a re-run after success does nothing), a stopped clean-up.
