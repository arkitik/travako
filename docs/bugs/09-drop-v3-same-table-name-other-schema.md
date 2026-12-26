# `drop-v3` mistakes another schema's table for its own

- **Severity:** Low (opt-in clean-up)
- **Status:** Open. Found by QC. PostgreSQL, MySQL, H2.

## What happens

A table such as `other.travako_job_event` that references a v3 table is taken for Travako's, so the drop stops partway. Oracle halts correctly.

## How to reproduce

Create that table with a foreign key to a v3 table, then run with `travako.drop-v3=true`.

## Where

`travako-liquibase/src/main/kotlin/io/arkitik/travako/liquibase/ForeignKeys.kt` / `DropGuard.kt`: referrers are compared by table name only.

## Stack trace

None captured (the database rejects the drop).

## Suggested fix

Compare the referrer's schema as well.
