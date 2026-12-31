# Validation

## M9

Needs a push and a pull request (owner approval).

1. Open a pull request with the workflow: the `verify` check passes, within 30 minutes.
2. On a throwaway branch break one assertion: the check fails and names the test.
3. On a throwaway branch add a function over the size limit: the check fails and names the rule.
4. Check the log for `SKIPPED` database lines: there are none.

## M1 and M2

With the shared databases already running (never start or stop them):

```bash
set -a; . .handoffs/env/db.env; set +a
mvn -B verify
```

M1 includes the start-up sync (built): `DeclaredJobSyncTest` "params changed through the api while the sync runs are
not overwritten" passes.

Expected: the new contract tests pass for the in-memory store and for the Exposed store on H2, PostgreSQL, MySQL and
Oracle. See [contracts/job-store.md](./contracts/job-store.md) for what they assert. Written first, they fail on the
current code.
