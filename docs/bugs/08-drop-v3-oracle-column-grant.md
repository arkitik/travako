# `drop-v3` on Oracle misses a column-level foreign key grant

- **Severity:** Low (opt-in clean-up)
- **Status:** Open. Found by QC.

## What happens

A foreign key from another schema, granted on a column only, is not seen. The drop stops after four v3 tables are gone. The operator's key is not removed.

## How to reproduce

`GRANT REFERENCES (uuid) ON <v3 table> TO other`, add the key from `other`, then run with `travako.drop-v3=true`.

## Where

`travako-liquibase/src/main/kotlin/io/arkitik/travako/liquibase/ForeignKeys.kt` reads `user_tab_privs_made` only.

## Stack trace

Oracle reports `ORA-02449`; the full trace was not kept.

## Suggested fix

Also read `user_col_privs_made`.
